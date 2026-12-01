package com.campusflow.account;

import com.campusflow.access.Actor;
import com.campusflow.access.GlobalRoleResolver;
import com.campusflow.domain.Authority;
import com.campusflow.domain.User;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.repository.AuthorityRepository;
import com.campusflow.repository.UserRepository;
import com.campusflow.shared.ApiException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Mutates the existing JHipster user and authority relation. */
@Service
public class UserAdministrationService {

    private final UserRepository users;
    private final AuthorityRepository authorities;
    private final GlobalRoleResolver roles;
    private final PasswordEncoder passwords;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final EntityManager entityManager;
    private final InvitationService invitations;

    public UserAdministrationService(
        UserRepository users,
        AuthorityRepository authorities,
        GlobalRoleResolver roles,
        PasswordEncoder passwords,
        JdbcTemplate jdbc,
        Clock clock,
        EntityManager entityManager,
        InvitationService invitations
    ) {
        this.invitations = invitations;
        this.users = users;
        this.authorities = authorities;
        this.roles = roles;
        this.passwords = passwords;
        this.jdbc = jdbc;
        this.clock = clock;
        this.entityManager = entityManager;
    }

    @Transactional
    public AccountDTO register(RegisterRequest request) {
        boolean hasToken = request.inviteToken() != null && !request.inviteToken().isBlank();
        InvitationService.Pending invitation = null;
        if (hasToken || invitations.inviteRequired()) {
            invitation = hasToken ? invitations.lockPending(request.inviteToken().strip()).orElse(null) : null;
            if (invitation == null) throw new ApiException(HttpStatus.FORBIDDEN, "registration.inviteRequired");
        } else if (request.email() == null || request.email().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "request.invalid");
        }
        PasswordPolicy.check(request.password());
        User user = new User();
        user.setLogin("cf-" + UUID.randomUUID().toString().replace("-", ""));
        user.setPassword(passwords.encode(request.password()));
        // With an invitation the e-mail, role and default locale come from the invitation, never from the request.
        String email = invitation != null ? invitation.email() : request.email();
        fill(user, request.firstName(), request.lastName(), email, request.preferredLocale());
        user.setActivated(true);
        user.setAuthorities(Set.of(authority(invitation != null ? invitation.role() : GlobalRole.STUDENT)));
        User saved = users.saveAndFlush(user);
        if (invitation != null) invitations.markAccepted(invitation, saved.getId());
        return account(saved);
    }

    @Transactional(readOnly = true)
    public AccountDTO profile(Actor actor) {
        return account(roles.requireCurrent(actor));
    }

    @Transactional
    public AccountDTO updateProfile(Actor actor, ProfileRequest request) {
        User user = roles.requireCurrent(actor);
        version(user, request.expectedVersion());
        fill(user, request.firstName(), request.lastName(), request.email(), request.preferredLocale());
        return account(users.saveAndFlush(user));
    }

    @Transactional(readOnly = true)
    public AdminUserDTO get(long id) {
        return admin(existing(id));
    }

    @Transactional(readOnly = true)
    public PageAdminUserDTO list(int page, int size, GlobalRole role, Boolean enabled, String sort) {
        if (page < 0 || size < 1 || size > 100) throw new ApiException(HttpStatus.BAD_REQUEST, "request.invalid");
        SortSpec ordering = SortSpec.parse(sort);
        List<AdminUserDTO> all = users
            .findAll(org.springframework.data.domain.Sort.by("id"))
            .stream()
            .filter(user -> user.getDeletedAt() == null)
            .filter(user -> enabled == null || user.isActivated() == enabled)
            .filter(user -> role == null || roles.fromAuthorities(user.getAuthorities()) == role)
            .sorted(ordering.comparator(roles))
            .map(this::admin)
            .toList();
        int from = (int) Math.min((long) page * size, all.size());
        int to = Math.min(from + size, all.size());
        return new PageAdminUserDTO(all.subList(from, to), page, size, all.size(), (all.size() + size - 1) / size);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminUserDTO create(Actor actor, AdminUserCreateRequest request) {
        lockAdministrationGate();
        requireCurrentAdministrator(actor);
        PasswordPolicy.check(request.password());
        User user = new User();
        user.setLogin("cf-" + UUID.randomUUID().toString().replace("-", ""));
        user.setPassword(passwords.encode(request.password()));
        fill(user, request.firstName(), request.lastName(), request.email(), request.preferredLocale());
        user.setActivated(true);
        user.setAuthorities(Set.of(authority(request.role())));
        return admin(users.saveAndFlush(user));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminUserDTO update(Actor actor, long id, AdminUserUpdateRequest request) {
        lockAdministrationAndUser(id);
        requireCurrentAdministrator(actor);
        User user = refreshExisting(id);
        version(user, request.expectedVersion());
        GlobalRole oldRole = roles.fromAuthorities(user.getAuthorities());
        boolean losesAvailableAdmin =
            oldRole == GlobalRole.ADMIN && user.isActivated() && (request.role() != GlobalRole.ADMIN || !request.enabled());
        if (losesAvailableAdmin) protectLastAdmin();
        if (oldRole != request.role()) {
            ensureUnlinked(user, oldRole);
            user.getAuthorities().clear();
            user.getAuthorities().add(authority(request.role()));
        }
        fill(user, request.firstName(), request.lastName(), request.email(), request.preferredLocale());
        user.setActivated(request.enabled());
        return admin(users.saveAndFlush(user));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(Actor actor, long id, long expectedVersion) {
        lockAdministrationAndUser(id);
        requireCurrentAdministrator(actor);
        User user = refreshExisting(id);
        version(user, expectedVersion);
        GlobalRole role = roles.fromAuthorities(user.getAuthorities());
        if (role == GlobalRole.ADMIN && user.isActivated()) protectLastAdmin();
        ensureUnlinked(user, role);
        user.setActivated(false);
        user.setDeletedAt(clock.instant());
        user.setDeletedByUserId(actor.userId());
        user.setDeletionReason("ADMIN deletion");
        users.saveAndFlush(user);
    }

    private void protectLastAdmin() {
        // lockAdministrationAndUser already serialized all admin mutations before reading this count.
        Integer count = jdbc.queryForObject(
            "select count(*) from jhi_user u join jhi_user_authority a on a.user_id=u.id where a.authority_name='ROLE_ADMIN' and u.activated and u.deleted_at is null",
            Integer.class
        );
        if (count == null || count <= 1) throw ApiException.conflict("admin.lastAvailable");
    }

    private void lockAdministrationAndUser(long id) {
        // Stable global lock precedes target User. Team workflows may lock Team -> User, never User -> Team here.
        lockAdministrationGate();
        jdbc.query("select id from jhi_user where id=? for update", rs -> {}, id);
    }

    private void lockAdministrationGate() {
        jdbc.queryForObject("select name from jhi_authority where name='ROLE_ADMIN' for update", String.class);
    }

    private void requireCurrentAdministrator(Actor actor) {
        Boolean valid = jdbc.queryForObject(
            "select exists(select 1 from jhi_user u join jhi_user_authority a on a.user_id=u.id " +
                "where u.id=? and u.activated and u.deleted_at is null and a.authority_name='ROLE_ADMIN')",
            Boolean.class,
            actor.userId()
        );
        if (!Boolean.TRUE.equals(valid)) throw ApiException.unauthorized();
    }

    private void ensureUnlinked(User user, GlobalRole role) {
        Long id = user.getId();
        if (role == GlobalRole.STUDENT) {
            Boolean linked = jdbc.queryForObject(
                "select exists(select 1 from cf_team_member where user_id=? and left_at is null union all select 1 from cf_project_member where user_id=? and left_at is null union all select 1 from cf_task t join cf_project p on p.id=t.project_id where t.assignee_id=? and t.status<>'DONE' and t.deleted_at is null and p.deleted_at is null and p.status<>'COMPLETED')",
                Boolean.class,
                id,
                id,
                id
            );
            if (Boolean.TRUE.equals(linked)) throw ApiException.conflict("user.linkedStudent");
        } else if (role == GlobalRole.MENTOR) {
            Boolean linked = jdbc.queryForObject(
                "select exists(select 1 from cf_project where mentor_id=? and deleted_at is null and status<>'COMPLETED')",
                Boolean.class,
                id
            );
            if (Boolean.TRUE.equals(linked)) throw ApiException.conflict("user.linkedMentor");
        }
    }

    private Authority authority(GlobalRole role) {
        String name = role == GlobalRole.STUDENT ? "ROLE_USER" : "ROLE_" + role.name();
        return authorities.findById(name).orElseThrow(() -> ApiException.conflict("role.missing"));
    }

    private User existing(long id) {
        return users
            .findOneWithAuthoritiesById(id)
            .filter(user -> user.getDeletedAt() == null)
            .orElseThrow(ApiException::notFound);
    }

    private User refreshExisting(long id) {
        User user = users.findOneWithAuthoritiesById(id).orElseThrow(ApiException::notFound);
        try {
            entityManager.refresh(user, LockModeType.NONE);
        } catch (EntityNotFoundException exception) {
            throw ApiException.notFound();
        }
        if (user.getDeletedAt() != null) throw ApiException.notFound();
        user.getAuthorities().size();
        return user;
    }

    private static void version(User user, long expected) {
        if (!Objects.equals(user.getVersion(), expected)) throw ApiException.conflict("version.conflict");
    }

    private static void fill(User user, String first, String last, String email, String locale) {
        user.setFirstName(first.strip());
        user.setLastName(last.strip());
        user.setEmail(email.strip().toLowerCase(Locale.ROOT));
        user.setLangKey(locale);
    }

    private AccountDTO account(User user) {
        return new AccountDTO(
            user.getId(),
            user.getFirstName(),
            user.getLastName(),
            user.getEmail(),
            roles.fromAuthorities(user.getAuthorities()),
            user.getLangKey(),
            user.isActivated(),
            user.getVersion()
        );
    }

    private AdminUserDTO admin(User user) {
        return new AdminUserDTO(
            user.getId(),
            user.getFirstName(),
            user.getLastName(),
            user.getEmail(),
            roles.fromAuthorities(user.getAuthorities()),
            user.getLangKey(),
            user.isActivated(),
            user.getVersion(),
            user.getCreatedDate()
        );
    }

    private record SortSpec(String field, boolean descending) {
        private static final Set<String> ALLOWED = Set.of(
            "id",
            "firstName",
            "lastName",
            "email",
            "role",
            "preferredLocale",
            "enabled",
            "version",
            "createdAt"
        );

        static SortSpec parse(String raw) {
            if (raw == null || raw.isBlank()) return new SortSpec("id", false);
            String[] parts = raw.split(",", -1);
            if (
                parts.length != 2 || !ALLOWED.contains(parts[0]) || !(parts[1].equalsIgnoreCase("asc") || parts[1].equalsIgnoreCase("desc"))
            ) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "request.invalid");
            }
            return new SortSpec(parts[0], parts[1].equalsIgnoreCase("desc"));
        }

        Comparator<User> comparator(GlobalRoleResolver roles) {
            Comparator<User> comparator = switch (field) {
                case "firstName" -> Comparator.comparing(User::getFirstName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER));
                case "lastName" -> Comparator.comparing(User::getLastName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER));
                case "email" -> Comparator.comparing(User::getEmail, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER));
                case "role" -> Comparator.comparing(user -> roles.fromAuthorities(user.getAuthorities()));
                case "preferredLocale" -> Comparator.comparing(User::getLangKey, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER));
                case "enabled" -> Comparator.comparing(User::isActivated);
                case "version" -> Comparator.comparing(User::getVersion, Comparator.nullsLast(Long::compareTo));
                case "createdAt" -> Comparator.comparing(User::getCreatedDate, Comparator.nullsLast(java.time.Instant::compareTo));
                default -> Comparator.comparing(User::getId);
            };
            if (descending) comparator = comparator.reversed();
            if (!field.equals("id")) comparator = comparator.thenComparing(User::getId);
            return comparator;
        }
    }
}

record PageAdminUserDTO(List<AdminUserDTO> content, int page, int size, long totalElements, int totalPages) {}
