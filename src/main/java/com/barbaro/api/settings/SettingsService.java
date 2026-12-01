package com.barbaro.api.settings;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Codes;
import com.barbaro.api.files.FileService;
import com.barbaro.api.files.StoredFile;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

import static com.barbaro.api.settings.SettingsDtos.*;

@Service
public class SettingsService {
    private final CompanySettingsRepository repo;
    private final CommercialTermRepository terms;
    private final DocumentSequenceService sequences;
    private final FileService files;
    private final AuditService audit;

    public SettingsService(CompanySettingsRepository repo, CommercialTermRepository terms, DocumentSequenceService sequences,
                           FileService files, AuditService audit) {
        this.repo = repo;
        this.terms = terms;
        this.sequences = sequences;
        this.files = files;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public CompanySettings entity() {
        return repo.findById((short) 1).orElseThrow(() -> new IllegalStateException("Falta la configuración general"));
    }

    @Transactional(readOnly = true)
    public CompanyDto company() {
        CompanySettings s = entity();
        return new CompanyDto(s.getTradeName(), s.getLegalName(), s.getPhone(), s.getEmail(), s.getAddress(), s.getRfc(),
                s.getTaxInfo(), s.getWebsite(), s.getLogoFileId() == null ? null : files.dto(s.getLogoFileId()), s.getVersion());
    }

    @Transactional
    public CompanyDto updateCompany(CompanyRequest req) {
        CompanySettings s = entity();
        checkVersion(s.getVersion(), req.version());
        s.setTradeName(req.tradeName().trim());
        s.setLegalName(Codes.blankToNull(req.legalName()));
        s.setPhone(Codes.blankToNull(req.phone()));
        s.setEmail(Codes.blankToNull(req.email()));
        s.setAddress(Codes.blankToNull(req.address()));
        s.setRfc(req.rfc() == null || req.rfc().isBlank() ? null : req.rfc().trim().toUpperCase(Locale.ROOT));
        s.setTaxInfo(Codes.blankToNull(req.taxInfo()));
        s.setWebsite(Codes.blankToNull(req.website()));
        if (!Objects.equals(s.getLogoFileId(), req.logoFileId())) {
            files.unlink(s.getLogoFileId());
            files.link(req.logoFileId(), StoredFile.Purpose.LOGO);
            s.setLogoFileId(req.logoFileId());
        }
        s.setUpdatedBy(CurrentUser.id());
        repo.saveAndFlush(s);
        audit.record("SETTINGS_COMPANY_UPDATED", "SETTINGS", 1, "Actualizó la identidad de la empresa");
        return company();
    }

    @Transactional(readOnly = true)
    public CommercialDto commercial() {
        CompanySettings s = entity();
        boolean showMarkup = CurrentUser.has(Perms.COSTS_VIEW) || CurrentUser.has(Perms.SETTINGS_MANAGE);
        return new CommercialDto(s.getCurrency(), s.getTaxRate(),
                showMarkup ? s.getMarkupStrategy() : null, showMarkup ? s.getMarkupPercent() : null,
                s.getMarkupStrategy() != null,
                s.getMaxDiscountPercent(), s.getQuotationValidityDays(), s.getAdvancePercent(), s.getDefaultManufacturingDays(),
                s.isAllowCustomerCredit(), s.isFreightTaxable(), s.getTimezone(), s.getVersion());
    }

    @Transactional
    public CommercialDto updateCommercial(CommercialRequest req) {
        CompanySettings s = entity();
        checkVersion(s.getVersion(), req.version());
        boolean hasStrategy = req.markupStrategy() != null && !req.markupStrategy().isBlank();
        if (hasStrategy != (req.markupPercent() != null)) {
            throw ApiException.field("markupPercent", "Indica la estrategia y el porcentaje juntos (o deja ambos vacíos).");
        }
        if ("MARGIN_ON_SALE".equals(req.markupStrategy()) && req.markupPercent().compareTo(new BigDecimal("100")) >= 0) {
            throw ApiException.field("markupPercent", "El margen sobre venta debe ser menor a 100%.");
        }
        Map<String, Object> before = snapshot(s);
        s.setTaxRate(req.taxRate());
        s.setMarkupStrategy(hasStrategy ? req.markupStrategy() : null);
        s.setMarkupPercent(hasStrategy ? req.markupPercent() : null);
        s.setMaxDiscountPercent(req.maxDiscountPercent());
        s.setQuotationValidityDays(req.quotationValidityDays());
        s.setAdvancePercent(req.advancePercent());
        s.setDefaultManufacturingDays(req.defaultManufacturingDays());
        s.setAllowCustomerCredit(req.allowCustomerCredit());
        s.setFreightTaxable(req.freightTaxable());
        s.setUpdatedBy(CurrentUser.id());
        repo.saveAndFlush(s);
        audit.record("SETTINGS_COMMERCIAL_UPDATED", "SETTINGS", 1, "Cambió la configuración comercial", before, snapshot(s));
        return commercial();
    }

    @Transactional(readOnly = true)
    public DocumentTemplatesDto documentTemplates() {
        var seqs = sequences.list();
        var q = seqs.stream().filter(x -> x.code().equals("QUOTATION")).findFirst().orElseThrow();
        var o = seqs.stream().filter(x -> x.code().equals("ORDER")).findFirst().orElseThrow();
        return new DocumentTemplatesDto(q.prefix(), q.padding(), q.nextValue(), o.prefix(), o.padding(), o.nextValue(),
                entity().getQuotationFooterNote(),
                terms.findAllByOrderBySortOrderAscIdAsc().stream().map(SettingsService::toTermDto).toList());
    }

    @Transactional
    public DocumentTemplatesDto updateDocumentTemplates(DocumentTemplatesRequest req) {
        sequences.update("QUOTATION", req.quotationPrefix(), req.quotationPadding(), req.quotationNext());
        sequences.update("ORDER", req.orderPrefix(), req.orderPadding(), req.orderNext());
        CompanySettings s = entity();
        s.setQuotationFooterNote(Codes.blankToNull(req.footerNote()));
        repo.save(s);
        if (req.terms() != null) {
            Map<Long, CommercialTerm> existing = new HashMap<>();
            terms.findAll().forEach(t -> existing.put(t.getId(), t));
            Set<Long> kept = new HashSet<>();
            int order = 1;
            for (TermRequest tr : req.terms()) {
                CommercialTerm t = tr.id() != null ? existing.get(tr.id()) : null;
                if (t == null) t = new CommercialTerm();
                t.setTitle(tr.title().trim());
                t.setBody(tr.body().trim());
                t.setActive(tr.active());
                t.setSortOrder(order++);
                terms.save(t);
                kept.add(t.getId());
            }
            existing.values().stream().filter(t -> !kept.contains(t.getId())).forEach(terms::delete);
        }
        audit.record("SETTINGS_DOCUMENTS_UPDATED", "SETTINGS", 1, "Actualizó folios y condiciones comerciales");
        return documentTemplates();
    }

    /** Condiciones vigentes para guardar como snapshot en una cotización. */
    @Transactional(readOnly = true)
    public List<TermSnapshot> currentTerms() {
        return terms.findByActiveTrueOrderBySortOrderAscIdAsc().stream()
                .map(t -> new TermSnapshot(t.getTitle(), t.getBody())).toList();
    }

    public record TermSnapshot(String title, String body) {}

    private static Map<String, Object> snapshot(CompanySettings s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("taxRate", s.getTaxRate());
        m.put("markupStrategy", s.getMarkupStrategy());
        m.put("markupPercent", s.getMarkupPercent());
        m.put("maxDiscountPercent", s.getMaxDiscountPercent());
        m.put("quotationValidityDays", s.getQuotationValidityDays());
        m.put("advancePercent", s.getAdvancePercent());
        m.put("allowCustomerCredit", s.isAllowCustomerCredit());
        return m;
    }

    private static TermDto toTermDto(CommercialTerm t) {
        return new TermDto(t.getId(), t.getTitle(), t.getBody(), t.getSortOrder(), t.isActive());
    }

    private static void checkVersion(Long current, Long expected) {
        if (expected != null && !expected.equals(current)) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(CompanySettings.class, expected);
        }
    }
}
