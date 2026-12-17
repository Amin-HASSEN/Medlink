package fr.medilink.auth;

import static fr.medilink.core.WebSupport.require;
import static org.springframework.http.HttpStatus.*;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class IdentityService {
    static final Duration REFRESH_LIFETIME = Duration.ofDays(7);
    private final AccountRepository accounts;
    private final JdbcTemplate db;
    private final Tokens tokens;
    private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(12);
    private final String dummyHash = bcrypt.encode(UUID.randomUUID().toString());

    IdentityService(AccountRepository accounts, JdbcTemplate db, Tokens tokens) {
        this.accounts = accounts;
        this.db = db;
        this.tokens = tokens;
    }

    @Transactional
    MailAction register(AuthController.Registration request, boolean doctor) {
        require(!request.name().isBlank() && validNewPassword(request.password()), BAD_REQUEST,
                "Mot de passe invalide (12 caractères minimum, 72 octets maximum).");
        require(!doctor || request.professionalNumber() != null && !request.professionalNumber().isBlank(),
                BAD_REQUEST, "Numéro professionnel obligatoire.");
        Account account = accounts.saveAndFlush(new Account(email(request.email()), request.name().strip(),
                bcrypt.encode(request.password()), doctor ? "DOCTOR" : "PATIENT", "PENDING_EMAIL",
                doctor ? request.professionalNumber().strip() : null));
        return newAction(account, "activation");
    }

    @Transactional
    MailAction requestAction(String address, String purpose) {
        var existing = accounts.findByEmail(email(address));
        if (existing.isEmpty()) return null;
        Account account = locked(existing.get().id);
        if (purpose.equals("activation") && account.status.equals("PENDING_EMAIL")
                || purpose.equals("reset") && account.status.equals("ACTIVE")) {
            return newAction(account, purpose);
        }
        return null;
    }

    private MailAction newAction(Account account, String purpose) {
        String secret = tokens.opaque();
        db.update("DELETE FROM action_tokens WHERE account_id=? AND purpose=?", account.id, purpose);
        db.update("INSERT INTO action_tokens (token_hash,account_id,purpose,expires_at) VALUES (?,?,?,?)",
                Tokens.digest(secret), account.id, purpose, Instant.now().plus(Duration.ofMinutes(30)));
        return new MailAction(account.email, purpose, secret);
    }

    @Transactional
    void applyAction(String secret, String purpose, String password) {
        String hash = Tokens.digest(secret);
        var ids = db.queryForList("SELECT account_id FROM action_tokens WHERE token_hash=? AND purpose=?",
                String.class, hash, purpose);
        require(!ids.isEmpty(), BAD_REQUEST, "Lien expiré ou déjà utilisé.");
        Account account = locked(ids.get(0));
        int used = db.update("DELETE FROM action_tokens WHERE token_hash=? AND expires_at>CURRENT_TIMESTAMP(6)", hash);
        require(used == 1, BAD_REQUEST, "Lien expiré ou déjà utilisé.");
        if (purpose.equals("activation")) {
            require(account.status.equals("PENDING_EMAIL"), CONFLICT, "Activation indisponible.");
            account.status = account.role.equals("DOCTOR") ? "PENDING_APPROVAL" : "ACTIVE";
        } else {
            require(account.status.equals("ACTIVE") && validNewPassword(password), BAD_REQUEST,
                    "Réinitialisation indisponible ou mot de passe invalide.");
            account.passwordHash = bcrypt.encode(password);
            revokeAccount(account.id);
        }
    }

    @Transactional
    Session login(String address, String password) {
        var existing = accounts.findByEmail(email(address));
        Account account = existing.isPresent() ? locked(existing.get().id) : null;
        boolean verified = password.getBytes(StandardCharsets.UTF_8).length <= 72
                && bcrypt.matches(password, account == null ? dummyHash : account.passwordHash);
        require(verified && account != null && account.status.equals("ACTIVE"), UNAUTHORIZED,
                "Identifiants invalides ou compte indisponible.");
        return issue(account, UUID.randomUUID().toString(), Instant.now().plus(REFRESH_LIFETIME));
    }

    @Transactional
    Session rotate(String secret) {
        if (secret == null || !secret.matches("[A-Za-z0-9_-]{43}")) return null;
        String hash = Tokens.digest(secret);
        var ids = db.queryForList("SELECT account_id FROM refresh_tokens WHERE token_hash=?", String.class, hash);
        if (ids.isEmpty()) return null;
        Account account = locked(ids.get(0));
        var current = db.query("""
                SELECT family,expires_at,consumed,revoked FROM refresh_tokens WHERE token_hash=? FOR UPDATE
                """, (row, n) -> new Refresh(row.getString(1), row.getTimestamp(2).toInstant(),
                row.getBoolean(3), row.getBoolean(4)), hash).get(0);
        if (current.consumed()) {
            db.update("UPDATE refresh_tokens SET revoked=TRUE WHERE family=?", current.family());
            return null;
        }
        if (current.revoked() || !current.expires().isAfter(Instant.now()) || !account.status.equals("ACTIVE")) return null;
        db.update("UPDATE refresh_tokens SET consumed=TRUE WHERE token_hash=?", hash);
        return issue(account, current.family(), current.expires());
    }

    @Transactional
    void logout(String secret) {
        if (secret == null || !secret.matches("[A-Za-z0-9_-]{43}")) return;
        var hashes = db.queryForList("SELECT account_id FROM refresh_tokens WHERE token_hash=?",
                String.class, Tokens.digest(secret));
        if (hashes.isEmpty()) return;
        locked(hashes.get(0));
        db.update("""
                UPDATE refresh_tokens t JOIN refresh_tokens presented ON t.family=presented.family
                SET t.revoked=TRUE WHERE presented.token_hash=?
                """, Tokens.digest(secret));
    }

    private Session issue(Account account, String family, Instant expiry) {
        String secret = tokens.opaque();
        db.update("INSERT INTO refresh_tokens (token_hash,account_id,family,expires_at) VALUES (?,?,?,?)",
                Tokens.digest(secret), account.id, family, expiry);
        return new Session(account.view(), tokens.access(account), secret, expiry);
    }

    @Transactional(readOnly = true)
    Account.View profile(String id) {
        return accounts.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND)).view();
    }

    @Transactional
    Account.View update(String id, String name) {
        require(!name.isBlank(), BAD_REQUEST, "Nom obligatoire.");
        Account account = locked(id);
        require(account.status.equals("ACTIVE"), FORBIDDEN, "Compte indisponible.");
        account.displayName = name.strip();
        return account.view();
    }

    @Transactional(readOnly = true)
    List<Account.View> list(int page) {
        return accounts.findAll(PageRequest.of(page, 100, org.springframework.data.domain.Sort.by("createdAt").descending()))
                .stream().map(Account::view).toList();
    }

    @Transactional
    Account.View changeStatus(String id, String status) {
        Account account = locked(id);
        boolean changed = !account.role.equals("ADMIN") && switch (status) {
            case "ACTIVE" -> List.of("PENDING_APPROVAL", "DISABLED").contains(account.status);
            case "REJECTED" -> account.role.equals("DOCTOR") && account.status.equals("PENDING_APPROVAL");
            case "DISABLED" -> account.status.equals("ACTIVE");
            default -> false;
        };
        require(changed, CONFLICT, "Transition de statut interdite.");
        account.status = status;
        if (!status.equals("ACTIVE")) revokeAccount(id);
        return account.view();
    }

    private void revokeAccount(String id) {
        db.update("UPDATE refresh_tokens SET revoked=TRUE WHERE account_id=?", id);
    }

    private Account locked(String id) {
        return accounts.lockById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    private static boolean validNewPassword(String password) {
        return password != null && password.length() >= 12 && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    private static String email(String address) {
        return address.strip().toLowerCase(Locale.ROOT);
    }

    record MailAction(String address, String purpose, String secret) {}
    record Session(Account.View account, String accessToken, String refreshToken, Instant expiresAt) {}
    private record Refresh(String family, Instant expires, boolean consumed, boolean revoked) {}

    @Configuration(proxyBeanMethods = false)
    static class Bootstrap {
        @Bean
        ApplicationRunner initialAdmin(AccountRepository accounts,
                                       @Value("${BOOTSTRAP_ADMIN_EMAIL:}") String address,
                                       @Value("${BOOTSTRAP_ADMIN_PASSWORD:}") String password) {
            return args -> {
                if (address.isBlank() && password.isBlank()) return;
                if (address.isBlank() || !validNewPassword(password)) {
                    throw new IllegalArgumentException("Invalid administrator bootstrap configuration");
                }
                if (accounts.findByEmail(email(address)).isEmpty()) {
                    accounts.save(new Account(email(address), "Administration MediLink", new BCryptPasswordEncoder(12)
                            .encode(password), "ADMIN", "ACTIVE", null));
                }
            };
        }
    }
}
