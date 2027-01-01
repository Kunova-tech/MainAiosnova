package com.aiosnova.mainaios.auth;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The admins who may enter every merchant. They are named in the server's settings, so nobody can give
 * themselves this through Main, and removing an email takes it away at the next restart.
 */
@Component
public class SuperAdmins {

    private final Set<String> emails;

    public SuperAdmins(@Value("${app.super-admin-emails:}") String emails) {
        this.emails = Arrays.stream(emails.split(","))
                .map(SuperAdmins::normalize)
                .filter(email -> !email.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    public boolean includes(String email) {
        return emails.contains(normalize(email));
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
