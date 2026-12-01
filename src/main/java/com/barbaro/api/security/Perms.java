package com.barbaro.api.security;

/** Códigos de permisos (deben coincidir con la tabla permissions). */
public final class Perms {
    private Perms() {}

    public static final String DASHBOARD_VIEW = "DASHBOARD_VIEW";
    public static final String USERS_VIEW = "USERS_VIEW";
    public static final String USERS_CREATE = "USERS_CREATE";
    public static final String USERS_UPDATE = "USERS_UPDATE";
    public static final String USERS_DISABLE = "USERS_DISABLE";
    public static final String ROLES_MANAGE = "ROLES_MANAGE";
    public static final String CATEGORIES_MANAGE = "CATEGORIES_MANAGE";
    public static final String PRODUCTS_VIEW = "PRODUCTS_VIEW";
    public static final String PRODUCTS_CREATE = "PRODUCTS_CREATE";
    public static final String PRODUCTS_UPDATE = "PRODUCTS_UPDATE";
    public static final String PRODUCTS_ARCHIVE = "PRODUCTS_ARCHIVE";
    public static final String MATERIALS_MANAGE = "MATERIALS_MANAGE";
    public static final String ATTRIBUTES_MANAGE = "ATTRIBUTES_MANAGE";
    public static final String PRICING_VIEW = "PRICING_VIEW";
    public static final String PRICING_MANAGE = "PRICING_MANAGE";
    public static final String COSTS_VIEW = "COSTS_VIEW";
    public static final String CUSTOMERS_MANAGE = "CUSTOMERS_MANAGE";
    public static final String QUOTATIONS_VIEW = "QUOTATIONS_VIEW";
    public static final String QUOTATIONS_CREATE = "QUOTATIONS_CREATE";
    public static final String QUOTATIONS_UPDATE = "QUOTATIONS_UPDATE";
    public static final String QUOTATIONS_SEND = "QUOTATIONS_SEND";
    public static final String QUOTATIONS_ACCEPT = "QUOTATIONS_ACCEPT";
    public static final String QUOTATIONS_DISCOUNT = "QUOTATIONS_DISCOUNT";
    public static final String ORDERS_VIEW = "ORDERS_VIEW";
    public static final String ORDERS_MANAGE = "ORDERS_MANAGE";
    public static final String SUPPLIERS_MANAGE = "SUPPLIERS_MANAGE";
    public static final String CUSTOMER_PAYMENTS_VIEW = "CUSTOMER_PAYMENTS_VIEW";
    public static final String CUSTOMER_PAYMENTS_REGISTER = "CUSTOMER_PAYMENTS_REGISTER";
    public static final String SUPPLIER_PAYMENTS_VIEW = "SUPPLIER_PAYMENTS_VIEW";
    public static final String SUPPLIER_PAYMENTS_REGISTER = "SUPPLIER_PAYMENTS_REGISTER";
    public static final String PAYMENTS_VOID = "PAYMENTS_VOID";
    public static final String PROFITS_VIEW = "PROFITS_VIEW";
    public static final String SETTINGS_MANAGE = "SETTINGS_MANAGE";
    public static final String IMPORTS_MANAGE = "IMPORTS_MANAGE";
    public static final String AUDIT_VIEW = "AUDIT_VIEW";
}
