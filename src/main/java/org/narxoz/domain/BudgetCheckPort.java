package org.narxoz.domain;

public interface BudgetCheckPort {
    void check(RequestId id, String businessKey);
}
