package com.barbaro.api.auth;

import com.barbaro.api.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * Envío de correos mediante SMTP configurable (MAIL_HOST, MAIL_PORT, ...).
 * En desarrollo puede usarse Mailpit (docker compose) y además el enlace se escribe en el log
 * únicamente cuando app.mail.log-links=true (perfil dev). En producción nunca se registran tokens.
 */
@Service
public class MailService {
    private static final Logger log = LoggerFactory.getLogger(MailService.class);
    private final JavaMailSender sender;
    private final AppProperties props;

    public MailService(JavaMailSender sender, AppProperties props) {
        this.sender = sender;
        this.props = props;
    }

    public void sendPasswordReset(String to, String name, String link) {
        if (props.mail().logLinks()) {
            log.info("[DESARROLLO] Enlace de recuperación para {}: {}", to, link);
        }
        if (!props.mail().enabled()) {
            if (!props.mail().logLinks()) log.warn("El envío de correo está deshabilitado (MAIL_ENABLED=false); no se envió la recuperación.");
            return;
        }
        SimpleMailMessage msg = new SimpleMailMessage();
        msg.setFrom(props.mail().from());
        msg.setTo(to);
        msg.setSubject("BÁRBARO Interiorismo — Restablecer contraseña");
        msg.setText("""
                Hola %s,

                Recibimos una solicitud para restablecer tu contraseña del sistema administrativo de BÁRBARO.
                Abre el siguiente enlace (válido por 30 minutos y de un solo uso):

                %s

                Si no solicitaste este cambio, ignora este mensaje.
                """.formatted(name, link));
        try {
            sender.send(msg);
        } catch (Exception e) {
            log.error("No se pudo enviar el correo de recuperación: {}", e.getMessage());
        }
    }
}
