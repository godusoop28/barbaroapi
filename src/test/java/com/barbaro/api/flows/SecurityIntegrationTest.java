package com.barbaro.api.flows;

import com.barbaro.api.support.IntegrationTest;
import com.barbaro.api.support.TestData;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SecurityIntegrationTest extends IntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    private JsonNode login(String email, String password, int expected) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().is(expected)).andReturn();
        return mapper.readTree(r.getResponse().getContentAsString());
    }

    private String token(String email) throws Exception {
        return login(email, TestData.PASSWORD, 200).get("accessToken").asText();
    }

    @Test
    void quickAccessIsDisabledByDefault() throws Exception {
        mvc.perform(get("/api/v1/auth/quick-access")).andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));
        mvc.perform(post("/api/v1/auth/quick-access")).andExpect(status().isNotFound());
    }

    @Test
    void unauthenticatedRequestsAreRejected() throws Exception {
        mvc.perform(get("/api/v1/products")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/v1/products").header("Authorization", "Bearer token-falso")).andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPasswordAndLockout() throws Exception {
        JsonNode r = login("ventas@test.local", "incorrecta-1", 401);
        assertThat(r.get("detail").asText()).isEqualTo("Correo o contraseña incorrectos.");
        login("nadie@test.local", "x", 401);
        for (int i = 0; i < 4; i++) login("ventas@test.local", "incorrecta-1", 401);
        JsonNode locked = login("ventas@test.local", TestData.PASSWORD, 401);
        assertThat(locked.get("code").asText()).isEqualTo("ACCOUNT_LOCKED");
    }

    @Test
    void permissionsAreEnforcedByTheApi() throws Exception {
        String ventas = token("ventas@test.local");
        mvc.perform(get("/api/v1/products").header("Authorization", "Bearer " + ventas)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/pricing/rules").header("Authorization", "Bearer " + ventas)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/users").header("Authorization", "Bearer " + ventas)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/payments/payables").header("Authorization", "Bearer " + ventas)).andExpect(status().isForbidden());
        mvc.perform(patch("/api/v1/settings/commercial").header("Authorization", "Bearer " + ventas)
                .contentType(MediaType.APPLICATION_JSON).content("{\"taxRate\":16,\"maxDiscountPercent\":10,\"quotationValidityDays\":15,\"advancePercent\":60}"))
                .andExpect(status().isForbidden());
        // Detalle de producto sin costos para Ventas
        MvcResult r = mvc.perform(get("/api/v1/products/" + data.productId).header("Authorization", "Bearer " + ventas))
                .andExpect(status().isOk()).andReturn();
        JsonNode p = mapper.readTree(r.getResponse().getContentAsString());
        assertThat(p.get("pricing").path("totalCost").isMissingNode() || p.get("pricing").get("totalCost").isNull()).isTrue();
        assertThat(p.get("materials").get(0).path("unitPrice").isMissingNode() || p.get("materials").get(0).get("unitPrice").isNull()).isTrue();
        assertThat(p.get("pricing").get("unitPrice").decimalValue()).isEqualByComparingTo("38475.00");
        assertThat(p.get("costsVisible").asBoolean()).isFalse();
        // Finanzas sí ve costos
        String fin = token("finanzas@test.local");
        r = mvc.perform(get("/api/v1/products/" + data.productId).header("Authorization", "Bearer " + fin)).andReturn();
        assertThat(mapper.readTree(r.getResponse().getContentAsString()).get("pricing").get("totalCost").decimalValue()).isEqualByComparingTo("25650");
    }

    @Test
    void disabledUserLosesAccessImmediately() throws Exception {
        String ventas = token("ventas@test.local");
        String admin = token("admin@test.local");
        mvc.perform(patch("/api/v1/users/" + data.ventasId + "/status").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/products").header("Authorization", "Bearer " + ventas)).andExpect(status().isUnauthorized());
        login("ventas@test.local", TestData.PASSWORD, 403);
    }

    @Test
    void lastAdministratorCannotBeRemoved() throws Exception {
        String admin = token("admin@test.local");
        mvc.perform(patch("/api/v1/users/" + data.adminId + "/status").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}")).andExpect(status().isUnprocessableEntity());
        MvcResult roles = mvc.perform(get("/api/v1/roles").header("Authorization", "Bearer " + admin)).andReturn();
        long ventasRole = 0;
        for (JsonNode n : mapper.readTree(roles.getResponse().getContentAsString())) if (n.get("name").asText().equals("Ventas")) ventasRole = n.get("id").asLong();
        mvc.perform(patch("/api/v1/users/" + data.adminId).header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"roleIds\":[" + ventasRole + "]}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("LAST_ADMIN"));
    }

    @Test
    void refreshTokenRotationAndReuseDetection() throws Exception {
        JsonNode l = login("admin@test.local", TestData.PASSWORD, 200);
        String r1 = l.get("refreshToken").asText();
        MvcResult res = mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + r1 + "\"}")).andExpect(status().isOk()).andReturn();
        String r2 = mapper.readTree(res.getResponse().getContentAsString()).get("refreshToken").asText();
        assertThat(r2).isNotEqualTo(r1);
        // Reutilizar r1 dentro de la ventana de gracia: conflicto (no revoca)
        mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"" + r1 + "\"}"))
                .andExpect(status().isConflict());
        // Cerrar sesión revoca la familia
        mvc.perform(post("/api/v1/auth/logout").contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"" + r2 + "\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"" + r2 + "\"}"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void fileValidationRejectsExecutablesAndFakeImages() throws Exception {
        String admin = token("admin@test.local");
        MockMultipartFile exe = new MockMultipartFile("file", "virus.exe", "application/octet-stream", new byte[]{'M', 'Z', 1, 2, 3});
        mvc.perform(multipart("/api/v1/files/upload").file(exe).param("purpose", "PRODUCT_IMAGE").header("Authorization", "Bearer " + admin))
                .andExpect(status().isUnprocessableEntity());
        MockMultipartFile fake = new MockMultipartFile("file", "foto.jpg", "image/jpeg", "<script>alert(1)</script>".getBytes());
        mvc.perform(multipart("/api/v1/files/upload").file(fake).param("purpose", "PRODUCT_IMAGE").header("Authorization", "Bearer " + admin))
                .andExpect(status().isUnprocessableEntity());
        MockMultipartFile pdfAsImage = new MockMultipartFile("file", "x.png", "image/png", "%PDF-1.4 test".getBytes());
        mvc.perform(multipart("/api/v1/files/upload").file(pdfAsImage).param("purpose", "PRODUCT_IMAGE").header("Authorization", "Bearer " + admin))
                .andExpect(status().isUnprocessableEntity());
        // Ventas no puede subir comprobantes de pago
        String ventas = token("ventas@test.local");
        MockMultipartFile pdf = new MockMultipartFile("file", "comprobante.pdf", "application/pdf", "%PDF-1.4 test".getBytes());
        mvc.perform(multipart("/api/v1/files/upload").file(pdf).param("purpose", "PAYMENT_RECEIPT").header("Authorization", "Bearer " + ventas))
                .andExpect(status().isForbidden());
        // Finanzas sí; otro usuario sin permisos no puede descargar el comprobante
        String fin = token("finanzas@test.local");
        MvcResult up = mvc.perform(multipart("/api/v1/files/upload").file(pdf).param("purpose", "PAYMENT_RECEIPT").header("Authorization", "Bearer " + fin))
                .andExpect(status().isCreated()).andReturn();
        long fileId = mapper.readTree(up.getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(get("/api/v1/files/" + fileId + "/content").header("Authorization", "Bearer " + ventas)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/files/" + fileId + "/content").header("Authorization", "Bearer " + fin)).andExpect(status().isOk());
    }

    @Test
    void sqlInjectionAndXssInputsAreHarmless() throws Exception {
        String admin = token("admin@test.local");
        mvc.perform(get("/api/v1/products").param("q", "' or 1=1; drop table products; --").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/customers").param("q", "%' or '1'='1").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/products").param("sort", "name; drop table users").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk());
        // El texto con HTML se guarda como dato, sin interpretarse (la presentación lo escapa)
        mvc.perform(post("/api/v1/customers").header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"<img src=x onerror=alert(1)>\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.firstName").value("<img src=x onerror=alert(1)>"));
    }

    @Test
    void validationErrorsIdentifyFields() throws Exception {
        String admin = token("admin@test.local");
        mvc.perform(post("/api/v1/customers").header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"\",\"email\":\"no-es-correo\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field=='firstName')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field=='email')]").exists());
    }

    @Test
    void corsOnlyAllowsConfiguredOrigins() throws Exception {
        mvc.perform(options("/api/v1/products").header("Origin", "https://malicioso.example")
                .header("Access-Control-Request-Method", "GET")).andExpect(status().isForbidden());
        mvc.perform(options("/api/v1/products").header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "GET")).andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"));
    }

    @Test
    void healthIsPublicButActuatorDetailsAreNot() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/actuator/env")).andExpect(status().is4xxClientError());
    }
}
