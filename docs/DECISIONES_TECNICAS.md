# Decisiones técnicas

| Decisión | Motivo |
|---|---|
| Spring Boot 3.5.x (no 4.0) | Rama estable y madura compatible con springdoc 2.8 y Jackson 2; menor riesgo |
| Next.js 16 + `proxy.ts` | Versión estable actual; *middleware* se llama ahora *proxy* |
| TypeScript 5.9 y TanStack Table 8 | TS 7 y Table 9 son muy recientes; se fijaron versiones con compatibilidad probada |
| Capa BFF en Route Handlers | Tokens en cookies HttpOnly del mismo origen; sin CORS de navegador; CSRF controlado |
| Recarga del usuario en cada solicitud | Desactivar usuarios o cambiar permisos surte efecto inmediato (≈1 consulta por solicitud; aceptable para el volumen) |
| Motor de precios como función pura + cargador | Pruebas rápidas y deterministas; la carga/validación de BD está separada |
| Tamaños como entidad (no atributo) | Determinan costo base, medidas y consumos |
| Rangos comerciales | Una regla por rango sirve para muchos materiales |
| Variantes bajo demanda con `ON CONFLICT` | Evita explosión combinatoria y duplicados concurrentes |
| Borradores conservan precio | Requisito: actualizar sólo por acción explícita que informe cambios |
| IVA a nivel documento | Una sola fuente para pantalla, PDF y pedidos; evita diferencias por redondeo de partidas |
| Folios con `UPDATE … RETURNING` | Sin huecos por errores y sin duplicados |
| Pagos con bloqueo de fila + idempotencia | Saldos exactos ante doble clic o usuarios simultáneos |
| PDFBox + fuentes OFL incrustadas (Cormorant Garamond, Inter) | Licencias compatibles, acentos y símbolos correctos, control total de paginación |
| Apache POI sin evaluar fórmulas | Seguridad: datos del archivo, no reglas |
| Cloudinary `authenticated` para comprobantes | Nunca URLs públicas permanentes de documentos financieros |
| Almacenamiento no configurado en prod | La API arranca sin Cloudinary y sólo bloquea las subidas con mensaje claro |
| Datos demo en un `ApplicationRunner` con perfil dev | Usa los servicios reales (totales consistentes) y nunca corre en prod |
| Sin Redis/colas/microservicios | No hay necesidad demostrable para el volumen esperado |
| Tipos TS escritos + `openapi.ts` generado | Tipos de dominio legibles; el generado sirve de referencia y verificación |
| Pruebas de integración con PostgreSQL local cuando no hay Docker | Mantener pruebas reales sin depender de Docker |
