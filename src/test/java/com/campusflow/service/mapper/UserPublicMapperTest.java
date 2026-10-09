package com.campusflow.service.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusflow.domain.User;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import tools.jackson.databind.json.JsonMapper;

class UserPublicMapperTest {

    @Test
    void publicProjectionDoesNotExposeCredentialsContactOrAuthorities() {
        User user = new User();
        user.setId(42L);
        user.setFirstName("Ayan");
        user.setLastName("A.");
        user.setLangKey("kk");
        user.setVersion(2L);
        user.setEmail("private@example.test");
        user.setPassword("secret-hash");

        var result = Mappers.getMapper(UserPublicMapper.class).toPublic(user);
        String json = JsonMapper.builder().build().writeValueAsString(result);
        assertThat(json).contains("Ayan", "kk", "\"version\":2");
        assertThat(json).doesNotContain("private@example.test", "secret-hash", "authorities", "email", "password");
    }
}
