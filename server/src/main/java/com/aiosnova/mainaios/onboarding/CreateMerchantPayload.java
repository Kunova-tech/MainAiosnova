package com.aiosnova.mainaios.onboarding;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CreateMerchantPayload(
        @NotBlank String merchantName,
        @NotNull @Valid Owner owner,
        @NotNull List<@NotNull @Valid Group> groups,
        @NotNull List<@NotNull @Valid Company> independentCompanies
) {
    public record Owner(
            @NotBlank String fullName,
            @NotBlank @Email String email,
            @NotBlank String phone
    ) {}

    public record Group(
            @NotBlank String name,
            @NotNull List<@NotNull @Valid Company> companies
    ) {}

    public record Company(
            @NotBlank String code,
            @NotBlank String name
    ) {}
}