package com.barbaro.api.auth;

import com.barbaro.api.common.ApiException;

/** Política mínima de contraseñas: 10+ caracteres, al menos una letra y un número. */
public final class PasswordPolicy {
    private PasswordPolicy() {}

    public static void validate(String field, String password) {
        if (password == null || password.length() < 10) {
            throw ApiException.field(field, "La contraseña debe tener al menos 10 caracteres.");
        }
        if (password.length() > 72) {
            throw ApiException.field(field, "La contraseña no puede tener más de 72 caracteres.");
        }
        if (!password.matches(".*[A-Za-zÁÉÍÓÚáéíóúÑñ].*") || !password.matches(".*\\d.*")) {
            throw ApiException.field(field, "La contraseña debe incluir letras y números.");
        }
    }
}
