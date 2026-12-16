package com.aiosnova.mainaios.onboarding;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateMerchantPayload(

        @NotBlank(message = "Merchant name is required.")
        @Size(max = 200, message = "Merchant name cannot exceed 200 characters.")
        @Pattern(
                regexp = NAME_PATTERN,
                message = "Merchant name must include a letter or number."
        )
        String merchantName,

        @NotNull(message = "Owner is required.")
        @Valid
        Owner owner,

        @NotNull(message = "Groups are required.")
        List<@NotNull @Valid Group> groups,

        @NotNull(message = "Independent companies are required.")
        List<@NotNull @Valid Company> independentCompanies

) {

    private static final String NAME_PATTERN =
            "(?s).*[\\p{L}\\p{N}].*";

    private static final String COMPANY_CODE_PATTERN =
            "(?=.*[\\p{L}\\p{N}])[\\p{L}\\p{N}._-]+";

    private static final String PHONE_PATTERN =
            "^\\+?[0-9]{8,14}$";

    public CreateMerchantPayload {
        merchantName = trim(merchantName);
    }

    public record Owner(

            @NotBlank(message = "Owner name is required.")
            @Size(max = 200, message = "Owner name cannot exceed 200 characters.")
            @Pattern(
                    regexp = NAME_PATTERN,
                    message = "Owner name must include a letter or number."
            )
            String fullName,

            @NotBlank(message = "Owner email is required.")
            @Email(message = "Enter a valid email address.")
            @Size(max = 254, message = "Owner email cannot exceed 254 characters.")
            String email,

            @NotBlank(message = "Phone number is required.")
            @Pattern(
                    regexp = PHONE_PATTERN,
                    message = "Enter 8 to 14 digits with an optional leading +."
            )
            String phone

    ) {
        public Owner {
            fullName = trim(fullName);
            email = trim(email);
        }
    }

    public record Group(

            @NotBlank(message = "Group name is required.")
            @Size(max = 200, message = "Group name cannot exceed 200 characters.")
            @Pattern(
                    regexp = NAME_PATTERN,
                    message = "Group name must include a letter or number."
            )
            String name,

            @NotNull(message = "Companies are required.")
            List<@NotNull @Valid Company> companies

    ) {
        public Group {
            name = trim(name);
        }
    }

    public record Company(

            @NotBlank(message = "Company code is required.")
            @Size(max = 64, message = "Company code cannot exceed 64 characters.")
            @Pattern(
                    regexp = COMPANY_CODE_PATTERN,
                    message = "Company code must include a letter or number. "
                            + "Only dots, hyphens and underscores are allowed as separators."
            )
            String code,

            @NotBlank(message = "Company name is required.")
            @Size(max = 200, message = "Company name cannot exceed 200 characters.")
            @Pattern(
                    regexp = NAME_PATTERN,
                    message = "Company name must include a letter or number."
            )
            String name

    ) {
        public Company {
            code = trim(code);
            name = trim(name);
        }
    }

    private static String trim(String value) {
        return value == null ? null : value.strip();
    }
}