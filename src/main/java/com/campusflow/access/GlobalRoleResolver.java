package com.campusflow.access;

import com.campusflow.domain.Authority;
import com.campusflow.domain.User;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.repository.UserRepository;
import com.campusflow.security.AuthoritiesConstants;
import com.campusflow.shared.ApiException;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Resolves the single product role from the existing JHipster authority relation. */
@Component
public class GlobalRoleResolver {

    private final UserRepository users;

    public GlobalRoleResolver(UserRepository users) {
        this.users = users;
    }

    public GlobalRole fromAuthorities(Set<Authority> authorities) {
        Set<String> names = authorities.stream().map(Authority::getName).collect(java.util.stream.Collectors.toSet());
        if (names.contains(AuthoritiesConstants.ADMIN)) return GlobalRole.ADMIN;
        if (names.contains(AuthoritiesConstants.HEAD)) return GlobalRole.HEAD;
        if (names.contains(AuthoritiesConstants.MENTOR)) return GlobalRole.MENTOR;
        if (names.contains(AuthoritiesConstants.USER)) return GlobalRole.STUDENT;
        throw ApiException.unauthorized();
    }

    @Transactional(readOnly = true)
    public User requireCurrent(Actor actor) {
        User user = users.findOneWithAuthoritiesById(actor.userId()).orElseThrow(ApiException::unauthorized);
        if (!user.isActivated() || user.getDeletedAt() != null || fromAuthorities(user.getAuthorities()) != actor.role()) {
            throw ApiException.unauthorized();
        }
        return user;
    }
}
