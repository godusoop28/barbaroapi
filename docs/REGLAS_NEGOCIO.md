# Reglas de negocio

## Cotizaciones

```mermaid
stateDiagram-v2
  [*] --> Borrador
  Borrador --> Emitida: Emitir
  Borrador --> Cancelada
  Emitida --> Enviada
  Emitida --> Aceptada
  Emitida --> Rechazada
  Emitida --> Vencida
  Enviada --> Aceptada
  Enviada --> Rechazada
  Enviada --> Vencida
  Aceptada --> Convertida: Convertir en pedido (una vez)
  Emitida --> Cancelada
  Enviada --> Cancelada
  Aceptada --> Cancelada
```

- Sólo los borradores se editan. Emitir congela precios y condiciones comerciales.
- Para cambiar una emitida se crea una **revisión** (`BAR-0007-R1`); al emitirla, las versiones vigentes anteriores se cancelan con el motivo “sustituida por la revisión…”.
- No se acepta una cotización vencida (se crea revisión). Un proceso diario marca como vencidas las emitidas/enviadas cuya vigencia terminó.
- Descuentos: requieren permiso; el descuento total no puede superar el máximo configurado; nunca importes negativos; el descuento general se aplica sobre el neto de partidas.
- Flete y embalaje: un solo importe por documento (sugerido por los productos con “cargo independiente”).
- Anticipo requerido = total × % de anticipo (60 % inicial pendiente de validar).

## Pedidos

```mermaid
stateDiagram-v2
  [*] --> Pendiente
  Pendiente --> Confirmado
  Confirmado --> EnFabricacion
  EnFabricacion --> ListoEntrega
  ListoEntrega --> Entregado
  ListoEntrega --> EnFabricacion
  Pendiente --> Cancelado
  Confirmado --> Cancelado
  EnFabricacion --> Cancelado
```

- Se crean sólo desde cotizaciones aceptadas; los importes vienen de la cotización y **no se editan**.
- El estado de fabricación es independiente del estado de pago.
- Cancelar exige motivo; los pagos registrados se conservan.

## Cobros a clientes

- Total cobrado = suma de movimientos válidos; saldo = total − cobrado; anticipo pendiente = máx(0, anticipo requerido − cobrado).
- Estado financiero: Sin pagos → Anticipo parcial → Anticipo cubierto → Pago parcial → Liquidado (o Saldo a favor si se permite).
- Por defecto se **rechaza** un cobro mayor al saldo (configurable: “permitir saldo a favor”).
- El tipo (anticipo/abono/liquidación) se determina automáticamente.
- Anular exige permiso `PAYMENTS_VOID` y motivo; el movimiento se conserva marcado como anulado.

## Pagos a proveedores

- Cada asignación proveedor–pedido tiene costo acordado, anticipo requerido y saldo propios.
- Un pago siempre pertenece a una asignación del **mismo pedido** (validado en servidor).
- No puede superar el saldo de la asignación; el costo acordado no puede quedar por debajo de lo pagado.

## Indicadores

- Cotizado ≠ vendido ≠ cobrado ≠ pendiente. La “diferencia cobros − pagos” **no es utilidad neta**.
- Utilidad bruta estimada = venta sin IVA − costos comparables (costos acordados con proveedores o, si aún no hay, el costo estimado de la cotización).

## Códigos

- Base: `PREFIJO-NNN` (ej. `SOF-001`), sugerido por categoría; se pueden conservar los códigos originales de BÁRBARO.
- Configuración: `BASE-TAMAÑO-OPCIÓN…` en el orden configurado de características (`SOF-001-3P-NOG-PRE`).
- Si cambia la nomenclatura, los documentos históricos conservan el código con el que se emitieron.
