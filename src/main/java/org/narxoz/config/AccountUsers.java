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

@Service
public class AccountUsers implements UserDetailsService {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;

    public AccountUsers(JdbcTemplate jdbc, PasswordEncoder encoder) {
        this.jdbc = jdbc;
        this.encoder = encoder;
    }

    public Optional<Account> register(String username, String password) {
        return add(username, password, "CLIENT");
    }

    @PreAuthorize("hasRole('ADMIN')")
    public Optional<Account> createOperator(String username, String password) {
        return add(username, password, "OPERATOR");
    }

    @PreAuthorize("hasRole('ADMIN')")
    public List<Account> operators() {
        return jdbc.query("""
                SELECT username, role, active FROM posttrack_account
                WHERE role = 'OPERATOR' ORDER BY username
                """, (row, i) -> new Account(row.getString("username"), row.getString("role"),
                row.getBoolean("active")));
    }

    @PreAuthorize("hasRole('ADMIN')")
    public Optional<Account> setOperatorActive(String username, boolean active) {
        return jdbc.query("""
                UPDATE posttrack_account
                SET active = ?,
                    token_version = token_version + CASE WHEN active <> ? THEN 1 ELSE 0 END
                WHERE username = ? AND role = 'OPERATOR'
                RETURNING username, role, active
                """, rows -> rows.next() ? Optional.of(new Account(rows.getString("username"),
                rows.getString("role"), rows.getBoolean("active"))) : Optional.empty(),
                active, active, normalize(username));
    }

    @Transactional
    public void bootstrapAdmin(String username, String password) {
        // Serialize bootstraps on the same database across application instances.
        jdbc.execute("SELECT pg_advisory_xact_lock(18374562)");
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM posttrack_account WHERE role = 'ADMIN')
                """, Boolean.class))) {
            return;
        }
        if (add(username, password, "ADMIN").isEmpty()) {
            throw new IllegalStateException("POSTTRACK_ADMIN_USERNAME is already taken");
        }
    }

    @Override
    public AccountPrincipal loadUserByUsername(String username) {
        String key = normalize(username);
        AccountPrincipal user = jdbc.query("""
                SELECT password_hash, role, active, token_version FROM posttrack_account WHERE username = ?
                """, rows -> rows.next() ? new AccountPrincipal(key, rows.getString("password_hash"),
                rows.getString("role"), rows.getBoolean("active"), rows.getLong("token_version")) : null, key);
        if (user == null) {
            throw new UsernameNotFoundException("Unknown user");
        }
        return user;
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

    private Optional<Account> add(String username, String password, String role) {
        String key = normalize(username);
        int inserted = jdbc.update("""
                INSERT INTO posttrack_account (username, password_hash, role)
                VALUES (?, ?, ?) ON CONFLICT (username) DO NOTHING
                """, key, encoder.encode(password), role);
        return inserted == 1 ? Optional.of(new Account(key, role, true)) : Optional.empty();
    }

    private static String normalize(String username) {
        return username.toLowerCase(Locale.ROOT);
    }

    public record Account(String username, String role, boolean active) {}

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
