package com.campusflow.account;

import com.campusflow.shared.ApiException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;

final class PasswordPolicy {
    private PasswordPolicy() {}

    static void check(String password) {
        if (password == null || password.length() < 4 || password.length() > 100 ||
            password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "password.invalid");
        }
    }
}
