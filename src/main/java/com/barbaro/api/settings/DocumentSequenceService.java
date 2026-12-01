package com.barbaro.api.settings;

import com.barbaro.api.common.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Folios seguros ante concurrencia: un único UPDATE ... RETURNING bloquea la fila de la secuencia,
 * de modo que dos usuarios simultáneos nunca obtienen el mismo número. Si la transacción de negocio
 * falla, el número no se consume (no hay huecos por errores), a cambio de serializar la emisión.
 */
@Service
public class DocumentSequenceService {
    private final JdbcTemplate jdbc;

    public record SequenceDto(String code, String prefix, long nextValue, int padding) {}

    public DocumentSequenceService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public String next(String code) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "update document_sequences set next_value = next_value + 1 where code = ? returning prefix, next_value - 1 as value, padding",
                code);
        if (rows.isEmpty()) throw new IllegalStateException("Secuencia no configurada: " + code);
        Map<String, Object> r = rows.get(0);
        long value = ((Number) r.get("value")).longValue();
        int padding = ((Number) r.get("padding")).intValue();
        return r.get("prefix") + "-" + String.format("%0" + padding + "d", value);
    }

    @Transactional(readOnly = true)
    public List<SequenceDto> list() {
        return jdbc.query("select code, prefix, next_value, padding from document_sequences order by code",
                (rs, i) -> new SequenceDto(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getInt(4)));
    }

    @Transactional
    public void update(String code, String prefix, Integer padding, Long nextValue) {
        if (prefix != null && !prefix.matches("^[A-Z0-9]{2,10}$")) {
            throw ApiException.field("prefix", "El prefijo debe tener de 2 a 10 letras mayúsculas o números.");
        }
        if (padding != null && (padding < 1 || padding > 10)) throw ApiException.field("padding", "Los dígitos deben estar entre 1 y 10.");
        Long current = jdbc.queryForObject("select next_value from document_sequences where code = ? for update", Long.class, code);
        if (current == null) throw ApiException.notFound("La secuencia");
        if (nextValue != null && nextValue < current) {
            throw ApiException.field("nextValue", "El siguiente número no puede ser menor al actual (" + current + ") para evitar folios duplicados.");
        }
        jdbc.update("update document_sequences set prefix = coalesce(?, prefix), padding = coalesce(?, padding), next_value = coalesce(?, next_value) where code = ?",
                prefix, padding, nextValue, code);
    }
}
