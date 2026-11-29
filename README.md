# fumiga-plagas-billing-service

Microservicio **billing** de Fumiga Plagas (ADR-004). Cuentas de cobro mensuales por contrato y pagos (HU-ADM-013).

- **Puerto:** 8095 (`FUMIGA_BILLING_PORT`). La web entra por el gateway en :8080.
- **Rutas:** `POST /api/v1/billing/generate` (ADMIN), `/api/v1/invoices/**` (ADMIN todo; CUSTOMER solo lee las suyas).
- **Base de datos:** esquema `billing`, migrado por [`fumiga-plagas-billing-db`](https://github.com/Kevin-Stiven-Lopez-Amaya404/fumiga-plagas-billing-db).
- **Depende de:** `customers-service` (contratos vigentes), con la sesión del administrador que genera las cuentas.
- **Eventos (ADR-005):** publica `billing.invoice.issued` y `billing.invoice.paid`.

## Reglas
- RN-BIL-01: una cuenta por cliente y mes con contrato vigente, por la cuota acordada. Número `FAC-AAAA-NNN`. Generar dos veces el mismo mes no duplica.
- RN-BIL-02: Pendiente, Pagada, Vencida (desde el día siguiente al vencimiento), Anulada. Abonos parciales; solo se anula sin pagos.
- RN-BIL-03: no es factura electrónica DIAN (fase posterior).
- **Por confirmar con el dueño:** IVA 19 % sobre la cuota (RN-BIL-04) y 30 días para pagar (RN-BIL-05). Están en `Invoice.TAX_PERCENT` y `Invoice.DAYS_TO_PAY`.

## Estructura (DDD + hexagonal)
`billing-core` (dominio y caso de uso `Billing`, sin Spring) · `billing-adapters` (JDBC, cliente HTTP de contratos, REST) · `billing-app` (arranque y seguridad) · `platform` (copia común).

## Pruebas
`mvn verify`. La CI las corre en cada PR.
