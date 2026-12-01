package com.campusflow.account;

import com.campusflow.domain.enumeration.GlobalRole;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import jakarta.validation.constraints.*;
import java.time.Instant;

/** Only fields in the public CampusFlow contract are accepted or serialized. */
final class AccountDtos {

    private AccountDtos() {}
}

record RegisterRequest(
    @NotBlank @Size(max = 200) String firstName,
    @NotBlank @Size(max = 200) String lastName,
    @Email @Size(max = 254) String email,
    @NotNull @Size(min = 4, max = 100) String password,
    @NotNull @Pattern(regexp = "kk|ru|en") String preferredLocale,
    @Size(max = 128) String inviteToken
) {
    @Override
    public String toString() {
        return "RegisterRequest[password=<redacted>, inviteToken=<redacted>]";
    }
}

record LoginRequest(@NotBlank @Email @Size(max = 254) String email, @NotNull @Size(min = 4, max = 100) String password) {
    @Override
    public String toString() {
        return "LoginRequest[password=<redacted>]";
    }
}

record LoginResult(String token, Instant expiresAt) {
    @Override
    public String toString() {
        return "LoginResult[token=<redacted>, expiresAt=" + expiresAt + "]";
    }
}

record ProfileRequest(
    @NotBlank @Size(max = 200) String firstName,
    @NotBlank @Size(max = 200) String lastName,
    @NotBlank @Email @Size(max = 254) String email,
    @NotNull @Pattern(regexp = "kk|ru|en") String preferredLocale,
    @NotNull @Min(0) Long expectedVersion
) {}

record AccountDTO(
    long id,
    String firstName,
    String lastName,
    String email,
    GlobalRole role,
    String preferredLocale,
    boolean enabled,
    long version
) {}

record AdminUserCreateRequest(
    @NotBlank @Size(max = 200) String firstName,
    @NotBlank @Size(max = 200) String lastName,
    @NotBlank @Email @Size(max = 254) String email,
    @NotNull @Size(min = 4, max = 100) String password,
    @NotNull GlobalRole role,
    @NotNull @Pattern(regexp = "kk|ru|en") String preferredLocale
) {
    @Override
    public String toString() {
        return "AdminUserCreateRequest[password=<redacted>]";
    }
}

record AdminUserUpdateRequest(
    @NotBlank @Size(max = 200) String firstName,
    @NotBlank @Size(max = 200) String lastName,
    @NotBlank @Email @Size(max = 254) String email,
    @NotNull GlobalRole role,
    @NotNull @Pattern(regexp = "kk|ru|en") String preferredLocale,
    @NotNull Boolean enabled,
    @NotNull @Min(0) Long expectedVersion
) {}

record AdminUserDTO(
    long id,
    String firstName,
    String lastName,
    String email,
    GlobalRole role,
    String preferredLocale,
    boolean enabled,
    long version,
    Instant createdAt
) {}

final class CategoryDraft {

    @NotBlank
    @Size(max = 200)
    private String nameKk;

    @NotBlank
    @Size(max = 200)
    private String nameRu;

    @NotBlank
    @Size(max = 200)
    private String nameEn;

    @Size(max = 10000)
    private String descriptionKk;

    @Size(max = 10000)
    private String descriptionRu;

    @Size(max = 10000)
    private String descriptionEn;

    public CategoryDraft() {}

    public String nameKk() {
        return nameKk;
    }

    public String nameRu() {
        return nameRu;
    }

    public String nameEn() {
        return nameEn;
    }

    public String descriptionKk() {
        return descriptionKk;
    }

    public String descriptionRu() {
        return descriptionRu;
    }

    public String descriptionEn() {
        return descriptionEn;
    }

    public void setNameKk(String value) {
        nameKk = value;
    }

    public void setNameRu(String value) {
        nameRu = value;
    }

    public void setNameEn(String value) {
        nameEn = value;
    }

    @JsonSetter(nulls = Nulls.FAIL)
    public void setDescriptionKk(String value) {
        descriptionKk = value;
    }

    @JsonSetter(nulls = Nulls.FAIL)
    public void setDescriptionRu(String value) {
        descriptionRu = value;
    }

    @JsonSetter(nulls = Nulls.FAIL)
    public void setDescriptionEn(String value) {
        descriptionEn = value;
    }
}

final class CategoryUpdateRequest {

    @NotBlank
    @Size(max = 200)
    private String nameKk;

    @NotBlank
    @Size(max = 200)
    private String nameRu;

    @NotBlank
    @Size(max = 200)
    private String nameEn;

    @Size(max = 10000)
    private String descriptionKk;

    @Size(max = 10000)
    private String descriptionRu;

    @Size(max = 10000)
    private String descriptionEn;

    @NotNull
    private Boolean active;

    @NotNull
    @Min(0)
    private Long expectedVersion;

    public CategoryUpdateRequest() {}

    public String nameKk() {
        return nameKk;
    }

    public String nameRu() {
        return nameRu;
    }

    public String nameEn() {
        return nameEn;
    }

    public String descriptionKk() {
        return descriptionKk;
    }

    public String descriptionRu() {
        return descriptionRu;
    }

    public String descriptionEn() {
        return descriptionEn;
    }

    public Boolean active() {
        return active;
    }

    public Long expectedVersion() {
        return expectedVersion;
    }

    public void setNameKk(String value) {
        nameKk = value;
    }

    public void setNameRu(String value) {
        nameRu = value;
    }

    public void setNameEn(String value) {
        nameEn = value;
    }

    @JsonSetter(nulls = Nulls.FAIL)
    public void setDescriptionKk(String value) {
        descriptionKk = value;
    }

    @JsonSetter(nulls = Nulls.FAIL)
    public void setDescriptionRu(String value) {
        descriptionRu = value;
    }

    @JsonSetter(nulls = Nulls.FAIL)
    public void setDescriptionEn(String value) {
        descriptionEn = value;
    }

    public void setActive(Boolean value) {
        active = value;
    }

    public void setExpectedVersion(Long value) {
        expectedVersion = value;
    }
}

@JsonInclude(JsonInclude.Include.NON_NULL)
record CategoryDTO(
    long id,
    String nameKk,
    String nameRu,
    String nameEn,
    String descriptionKk,
    String descriptionRu,
    String descriptionEn,
    boolean active,
    long version
) {}
