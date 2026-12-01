package com.barbaro.api.imports;

import java.util.List;
import java.util.Map;

/** Columnas de cada plantilla. Un asterisco indica columna obligatoria. */
public final class ImportDefinitions {
    private ImportDefinitions() {}

    public record Column(String header, boolean required, String example, String help) {}

    public static final Map<ImportJob.Type, List<Column>> COLUMNS = Map.of(
            ImportJob.Type.CATEGORIES, List.of(
                    new Column("Nombre", true, "Sofás", "Nombre visible de la categoría"),
                    new Column("Prefijo", true, "SOF", "2 a 10 letras o números; se usa en los códigos de producto"),
                    new Column("Descripción", false, "", ""),
                    new Column("Orden", false, "1", "Número entero")),
            ImportJob.Type.MATERIALS, List.of(
                    new Column("Código", true, "TEL-LIN-ARE", "Código único del material"),
                    new Column("Nombre", true, "Tela lino arena", ""),
                    new Column("Tipo de material", true, "Tapicería", "Nombre o código de un tipo existente"),
                    new Column("Rango comercial", false, "Premium", "Nombre o código de un rango del tipo"),
                    new Column("Unidad", true, "ML", "PZA, ML, M2, M3, KG, JGO, UND u otra registrada"),
                    new Column("Precio por unidad", false, "650.00", "Requiere permiso para administrar precios"),
                    new Column("Color", false, "#D9CDBE", "Formato #RRGGBB"),
                    new Column("Proveedor", false, "", "Nombre comercial de un proveedor existente"),
                    new Column("Descripción", false, "", ""),
                    new Column("Observaciones", false, "", "")),
            ImportJob.Type.PRODUCTS, List.of(
                    new Column("Código base", true, "SOF-001", "Se conserva tal cual (códigos originales de BÁRBARO)"),
                    new Column("Nombre", true, "Sofá Alba", ""),
                    new Column("Categoría", true, "SOF", "Prefijo o nombre de una categoría existente"),
                    new Column("Descripción", false, "", ""),
                    new Column("Descripción comercial", false, "", "Texto que aparece en la cotización"),
                    new Column("Días de fabricación", false, "45", "Número entero"),
                    new Column("Largo", false, "220", "Números en la unidad indicada"),
                    new Column("Ancho", false, "", ""),
                    new Column("Alto", false, "80", ""),
                    new Column("Profundidad", false, "95", ""),
                    new Column("Diámetro", false, "", ""),
                    new Column("Unidad de medida", false, "cm", "cm, mm, m o in"),
                    new Column("Modo de precio", false, "COSTO", "COSTO (a partir del costo) o FIJO (precio comercial fijo)"),
                    new Column("Costo base", false, "", "Requiere permiso para administrar precios"),
                    new Column("Precio fijo", false, "", "Requiere permiso para administrar precios"),
                    new Column("Activo", false, "Sí", "Sí o No")),
            ImportJob.Type.CUSTOMERS, List.of(
                    new Column("Nombre", true, "Cliente", ""),
                    new Column("Apellidos", false, "Ejemplo", ""),
                    new Column("Nombre comercial", false, "", ""),
                    new Column("Razón social", false, "", ""),
                    new Column("Teléfono", false, "3310000000", ""),
                    new Column("WhatsApp", false, "", ""),
                    new Column("Correo", false, "cliente@ejemplo.com", "Se usa para detectar duplicados"),
                    new Column("Dirección", false, "", ""),
                    new Column("Ciudad", false, "Guadalajara", ""),
                    new Column("Estado", false, "Jalisco", ""),
                    new Column("Código postal", false, "", "5 dígitos"),
                    new Column("RFC", false, "", "Sólo informativo"),
                    new Column("Observaciones", false, "", "")),
            ImportJob.Type.SUPPLIERS, List.of(
                    new Column("Nombre comercial", true, "Carpintería Ejemplo", "Se usa para detectar duplicados"),
                    new Column("Razón social", false, "", ""),
                    new Column("Contacto", false, "", ""),
                    new Column("Teléfono", false, "", ""),
                    new Column("Correo", false, "", ""),
                    new Column("Dirección", false, "", ""),
                    new Column("Especialidades", false, "Carpintería", ""),
                    new Column("Condiciones de pago", false, "50% anticipo", ""),
                    new Column("Días de entrega", false, "30", "Número entero"),
                    new Column("Observaciones", false, "", ""))
    );

    public static String typeName(ImportJob.Type t) {
        return switch (t) {
            case PRODUCTS -> "Productos";
            case CATEGORIES -> "Categorías";
            case MATERIALS -> "Materiales";
            case CUSTOMERS -> "Clientes";
            case SUPPLIERS -> "Proveedores";
        };
    }
}
