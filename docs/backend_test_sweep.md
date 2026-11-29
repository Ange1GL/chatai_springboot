# Pruebas del backend agrupadas

Este documento agrupa las pruebas automáticas que recorren el backend completo, primero el flujo del chat y después el admin.
No reemplaza a [test.md](test.md) (guía para probar a mano).

## Cómo correrlas

- No hace falta levantar la API: las pruebas arrancan la aplicación solas contra un PostgreSQL de Testcontainers.
- Solo necesitan **Docker encendido**.
- WhatsApp se simula (`WhatsAppClient` se reemplaza por una grabadora); lo demás es real: firma del webhook, cola de trabajos, conversación, base de datos y seguridad.

```powershell
./mvnw test -Dtest='ChatJourneyTest,AdminWalkthroughTest'
```

## 1. Flujo del chat — `ChatJourneyTest` (10 pruebas)

Cada mensaje entra por `POST /webhooks/whatsapp` firmado con `X-Hub-Signature-256`, igual que lo haría Meta.

| Escenario | Qué comprueba |
|---|---|
| Cliente nuevo agenda solo con toques | menú, servicio, día, hora y confirmar; la cita queda `CONFIRMED` y el admin la ve en `/admin/agenda` |
| Reserva en una sola frase y "sí" escrito | "quiero un corte el martes a las 4 pm" lleva directo al resumen |
| Horario ocupado | el segundo cliente recibe las opciones más cercanas y no ve la hora de otro |
| Parte del día | "en la mañana" y "más tarde" filtran las horas ofrecidas |
| Mensaje repetido | el mismo `wamid` se responde una sola vez |
| Número bloqueado | no agenda y el motivo interno nunca se muestra |
| Mensaje que no es texto | recibe respuesta y nada se rompe |
| Límite de 2 citas activas | la tercera no se confirma ni deja un apartado |
| Cancelar desde el chat | "mis citas", cita, cancelar, confirmar; el horario queda libre |
| El dueño cancela con motivo | el cliente no recibe mensaje y la hora se puede volver a reservar |

## 2. Admin — `AdminWalkthroughTest` (11 pruebas)

| Grupo | Qué comprueba |
|---|---|
| Permisos | 14 rutas de lectura: sin token 401, `ADMIN` 200 en las del negocio y 403 en las de sistema, `SUPERADMIN` 200 en todas |
| Rutas inexistentes | no se sirven a nadie |
| Escritura de sistema | crear usuarios y ajustes técnicos solo para `SUPERADMIN` |
| Configuración del negocio | servicios (precio entero, rechazo de `150.5` y de `{}`), horarios con descanso, día cerrado, nombre del negocio |
| Bloqueos de tiempo | cierran los horarios y al borrarlos todo vuelve igual |
| Lista negra | alta, duplicado 409, validaciones, baja y bitácora |
| Clientes | búsqueda, detalle, cursor y límite inválidos, anonimizar |
| Equipo y sistema | alta de usuario, duplicado, contraseña corta, desactivar, restablecer contraseña, salud, uso de IA, bitácora de acceso |
| Agenda | fechas inválidas y cita o servicio inexistentes |

## 3. Hallazgos de esta revisión

| # | Hallazgo | Estado |
|---|---|---|
| 1 | Existe una ruta pública `GET /hello` y `/hello.html` (`HelloController`, `static/hello.html` y un `permitAll` en `SecurityConfig`), sobrante de la primera versión. Contradice la regla de "todo lo no listado se deniega" y hace fallar `SecurityRoutesTest`. | Corregido: se borraron los tres |
| 2 | `WhatsAppWebhookTest` esperaba 403 para una ruta que ya no existe; el resultado correcto es 404. | Corregido |
| 3 | La instrucción de `AGENTS.md` sobre `JAVA_HOME` apunta a un JDK que no existe en esta máquina. | Pendiente de revisar |
| 4 | `AppointmentConstraintTest` falla de forma intermitente por el tiempo límite de sentencias cuando corre toda la suite; sola pasa. | Conocido, sin arreglar |
