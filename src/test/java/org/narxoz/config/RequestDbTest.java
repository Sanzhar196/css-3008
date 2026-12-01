package org.narxoz.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.narxoz.domain.BudgetCheckPort;
import org.narxoz.domain.DuplicateRequest;
import org.narxoz.domain.InvalidTransition;
import org.narxoz.domain.MissingRequest;
import org.narxoz.domain.RequestId;
import org.narxoz.domain.RequestStatus;
import org.narxoz.domain.RequestView;
import org.narxoz.persistence.RequestJpa;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.concurrent.DelegatingSecurityContextCallable;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

@SpringBootTest
class RequestDbTest {

    @Autowired RequestService service;
    @Autowired RequestJpa requests;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean BudgetCheckPort budgetCheck;
    private final List<String> testBusinessKeys = new ArrayList<>();

    @AfterEach
    void removeTestRows() {
        testBusinessKeys.forEach(key -> jdbc.update(
                "DELETE FROM purchase_request WHERE business_key = ?", key));
    }

    @Test
    void secondStatementRollsBack() {
        String key = testBusinessKey("PR-ROLLBACK");
        assertThrows(DuplicateRequest.class, () -> service.insertTwice(key));
        assertEquals(0, requests.count(key));
    }

    @Test
    void secondRequestKeepsTheFirst() {
        String key = testBusinessKey("PR-DUPLICATE");
        service.register(RequestId.newId(), key, "Laptops");
        assertThrows(DuplicateRequest.class,
                () -> service.register(RequestId.newId(), key, "Again"));
        assertEquals(1, requests.count(key));
    }

    @Test
    @WithMockUser(username = "manager", roles = "MANAGER")
    void managerApprovalPersistsStatus() {
        RequestId id = RequestId.newId();
        String key = testBusinessKey("PR-APPROVE");
        service.register(id, key, "Laptops");

        RequestView approved = service.approve(id, "manager");
        assertEquals(RequestStatus.APPROVED, approved.status());
        assertEquals(approved, service.require(id));
        assertEquals(approved, service.approve(id, "manager"));
        verify(budgetCheck).check(id, key);
        verifyNoMoreInteractions(budgetCheck);
    }

    @Test
    @WithMockUser(username = "clerk", roles = "CLERK")
    void clerkCannotCallApprovalServiceOrChangeStatus() {
        RequestId id = RequestId.newId();
        service.register(id, testBusinessKey("PR-CLERK"), "Laptops");

        assertThrows(AccessDeniedException.class, () -> service.approve(id, "clerk"));
        assertEquals(RequestStatus.DRAFT, service.require(id).status());
        verifyNoInteractions(budgetCheck);
    }

    @Test
    @WithMockUser(username = "manager", roles = "MANAGER")
    void missingAndRejectedRequestsNeverCheckBudget() {
        RequestId id = RequestId.newId();
        assertThrows(MissingRequest.class, () -> service.approve(id, "manager"));

        String key = testBusinessKey("PR-REJECTED");
        service.register(id, key, "Laptops");
        jdbc.update("UPDATE purchase_request SET status = ? WHERE business_key = ?", "REJECTED", key);
        assertThrows(InvalidTransition.class, () -> service.approve(id, "manager"));
        assertEquals(RequestStatus.REJECTED, service.require(id).status());
        verifyNoInteractions(budgetCheck);
    }

    @Test
    @WithMockUser(username = "manager", roles = "MANAGER")
    void concurrentApprovalAllowsOnlyOneTransition() throws Exception {
        RequestId id = RequestId.newId();
        String key = testBusinessKey("PR-CONCURRENT");
        service.register(id, key, "Laptops");
        var checkingBudget = new CountDownLatch(1);
        var releaseBudgetCheck = new CountDownLatch(1);
        doAnswer(call -> {
            checkingBudget.countDown();
            assertTrue(releaseBudgetCheck.await(5, TimeUnit.SECONDS), "Budget check was not released");
            return null;
        }).when(budgetCheck).check(id, key);
        Callable<RequestView> approval = () -> service.approve(id, "manager");

        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(new DelegatingSecurityContextCallable<>(approval));
            var secondStarted = new CountDownLatch(1);
            try {
                assertTrue(checkingBudget.await(5, TimeUnit.SECONDS), "First approval did not reach budget check");
                var second = pool.submit(new DelegatingSecurityContextCallable<>(() -> {
                    secondStarted.countDown();
                    return approval.call();
                }));
                assertTrue(secondStarted.await(5, TimeUnit.SECONDS), "Second approval did not start");
                assertThrows(TimeoutException.class, () -> second.get(300, TimeUnit.MILLISECONDS));
                verify(budgetCheck).check(id, key);
                releaseBudgetCheck.countDown();
                RequestView approved = first.get(5, TimeUnit.SECONDS);
                assertEquals(RequestStatus.APPROVED, approved.status());
                assertEquals(approved, second.get(5, TimeUnit.SECONDS));
            } finally {
                releaseBudgetCheck.countDown();
            }
        }
        assertEquals(RequestStatus.APPROVED, service.require(id).status());
        verifyNoMoreInteractions(budgetCheck);
    }

    private String testBusinessKey(String prefix) {
        String key = prefix + "-" + UUID.randomUUID();
        testBusinessKeys.add(key);
        return key;
    }
}
