package org.narxoz.config;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class AccountUsers implements UserDetailsService {
    public static final String CUSTOMER_CODE_PATTERN = "PT-[0-9]{10}";
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;

    public AccountUsers(JdbcTemplate jdbc, PasswordEncoder encoder) {
        this.jdbc = jdbc;
        this.encoder = encoder;
    }

    public Optional<Account> register(Profile profile, String password) {
        return add(profile, password, "CLIENT");
    }

    @PreAuthorize("hasRole('ADMIN')")
    public Optional<Account> createOperator(Profile profile, String password) {
        return add(profile, password, "OPERATOR");
    }

    @PreAuthorize("hasRole('ADMIN')")
    public List<Account> operators() {
        return jdbc.query("""
                SELECT username, email, role, active FROM posttrack_account
                WHERE role = 'OPERATOR' ORDER BY username
                """, (row, i) -> new Account(row.getString("username"), row.getString("email"), row.getString("role"),
                row.getBoolean("active")));
    }

    @PreAuthorize("hasRole('ADMIN')")
    public Optional<Account> setOperatorActive(String username, boolean active) {
        return jdbc.query("""
                UPDATE posttrack_account
                SET active = ?,
                    token_version = token_version + CASE WHEN active <> ? THEN 1 ELSE 0 END
                WHERE username = ? AND role = 'OPERATOR'
                RETURNING username, email, role, active
                """, rows -> rows.next() ? Optional.of(new Account(rows.getString("username"), rows.getString("email"),
                rows.getString("role"), rows.getBoolean("active"))) : Optional.empty(),
                active, active, normalize(username));
    }

    @Transactional
    public void bootstrapAdmin(String email, String password) {
        // Serialize bootstraps on the same database across application instances.
        jdbc.execute("SELECT pg_advisory_xact_lock(18374562)");
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM posttrack_account WHERE role = 'ADMIN')
                """, Boolean.class))) {
            return;
        }
        if (add(new Profile(null, null, email, null), password, "ADMIN").isEmpty()) {
            throw new IllegalStateException("POSTTRACK_ADMIN_EMAIL is already taken");
        }
    }

    @Override
    public AccountPrincipal loadUserByUsername(String email) {
        AccountPrincipal user = jdbc.query("""
                SELECT username, password_hash, role, active, token_version FROM posttrack_account
                WHERE email IS NOT NULL AND lower(email COLLATE "C") = ?
                """, rows -> rows.next() ? new AccountPrincipal(rows.getString("username"), rows.getString("password_hash"),
                rows.getString("role"), rows.getBoolean("active"), rows.getLong("token_version")) : null,
                AccountCredentials.normalizeEmail(email));
        if (user == null) {
            throw new UsernameNotFoundException("Unknown user");
        }
        return user;
    }

    public Profile profile(String accountId) {
        return jdbc.query("""
                SELECT first_name, last_name, email, phone FROM posttrack_account WHERE username = ?
                """, rows -> rows.next()
                ? new Profile(rows.getString("first_name"), rows.getString("last_name"),
                        rows.getString("email"), rows.getString("phone"))
                : new Profile(null, null, null, null), accountId);
    }

    @PreAuthorize("hasRole('CLIENT')")
    public Optional<String> customerCode(String accountId) {
        return jdbc.query("""
                SELECT customer_code FROM posttrack_account WHERE username = ? AND role = 'CLIENT' AND active
                """, rows -> rows.next() ? Optional.of(rows.getString("customer_code")) : Optional.empty(), accountId);
    }

    @PreAuthorize("hasRole('OPERATOR')")
    public Optional<ClientMatch> findClientByCode(String code) {
        return jdbc.query("""
                SELECT customer_code, first_name, last_name FROM posttrack_account
                WHERE customer_code = ? AND role = 'CLIENT' AND active
                """, rows -> rows.next() ? Optional.of(new ClientMatch(rows.getString("customer_code"),
                rows.getString("first_name"), rows.getString("last_name"))) : Optional.empty(), code);
    }

    boolean acceptsToken(String username, List<String> roles, long version) {
        if (username == null || roles == null || roles.size() != 1) {
            return false;
        }
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM posttrack_account
                    WHERE username = ? AND role = ? AND active AND token_version = ?
                )
                """, Boolean.class, username, roles.getFirst(), version));
    }

    private Optional<Account> add(Profile profile, String password, String role) {
        String key = UUID.randomUUID().toString().replace("-", "");
        String email = AccountCredentials.normalizeEmail(profile.email());
        int inserted = jdbc.update("""
                INSERT INTO posttrack_account (username, password_hash, role, first_name, last_name, email, phone)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (lower(email COLLATE "C")) WHERE email IS NOT NULL DO NOTHING
                """, key, encoder.encode(password), role, profile.firstName(), profile.lastName(), email, profile.phone());
        return inserted == 1 ? Optional.of(new Account(key, email, role, true)) : Optional.empty();
    }

    private static String normalize(String username) {
        return username.toLowerCase(Locale.ROOT);
    }

    public record Account(String username, String email, String role, boolean active) {}
    public record Profile(String firstName, String lastName, String email, String phone) {}
    public record ClientMatch(String customerCode, String firstName, String lastName) {}

    public static final class AccountPrincipal extends User {
        private final long tokenVersion;

        AccountPrincipal(String username, String passwordHash, String role, boolean active, long tokenVersion) {
            super(username, passwordHash, active, true, true, true,
                    List.of(new SimpleGrantedAuthority("ROLE_" + role)));
            this.tokenVersion = tokenVersion;
        }

        public long tokenVersion() {
            return tokenVersion;
        }
    }
}
