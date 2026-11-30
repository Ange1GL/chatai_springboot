# Plan: integrar el frontend (`frontend/`) con el backend Java

Estado: **Fases 0 a 5 hechas** (2026-11-29), probadas en navegador salvo completar y marcar "No asistió"; falta el resumen del día en Inicio y desplegar en el servidor real. Fecha del análisis: 2026-11-29.

## 1. Punto de partida

`frontend/` es Angular 21 + PrimeNG + Tailwind (plantilla `diamond-ng`), copiado de otro proyecto (`bookingapp`). Está escrito contra **otro backend**,
no contra el de Java. Lo que ya tiene y vale la pena conservar: login con cookies HttpOnly, interceptores (CSRF, refresh, errores, loader),
guards, layout principal, calendario (mes, semana, día), clientes, catálogo de precios, usuarios, landing y páginas legales.

Además: `frontend/` **no está en git** (aparece como `??`), la carpeta no tiene `scripts/audit.mjs` aunque `package.json` lo llama, y el
`environment.prod.ts` habla de CloudFront/API Gateway.

## 2. Diferencias que hay que resolver

| Tema | Frontend hoy | Backend Java |
|---|---|---|
| Prefijo de rutas | `/api/v1/...` | sin prefijo: `/auth/*`, `/admin/*` |
| Puerto en dev | `http://localhost:8082` | `PORT` por defecto 8082 (el Dockerfile usa 8080) |
| Login | `username` + contraseña | **email** + contraseña (`POST /auth/login`) |
| Respuesta de login | usuario con `roles[]` y `permissions[]` | `{ expiresIn, user: { id, email, fullName, role, active, mustChangePassword } }` (sin tokens en el cuerpo) |
| Roles | permisos finos (`USER_READ`, `ADMIN_ALL`...) | solo `ADMIN` y `SUPERADMIN` (SUPERADMIN hereda ADMIN) |
| Alta de usuarios | registro, código de un solo uso, crear contraseña, recuperación | no existen; el superadmin crea al usuario con contraseña temporal y el usuario la cambia (`POST /auth/change-password`) |
| Refresh | devuelve el usuario | devuelve solo `expiresIn` (hay que pedir `GET /auth/me`) |
| Citas | `GET /appointments?from&to` (lista, fechas locales) | `GET /admin/agenda?from&to&includeInactive` (por día, **Instant UTC** + `timeZone`, máximo 31 días) |
| Estados de cita | `Reserved` / `Cancelled` por id | texto: reservada, cancelada, completada, no-show, expirada |
| Acciones de cita | crear, cancelar | **completar, no-show, cancelar con motivo obligatorio** (`/admin/cancellation-reasons`); **no hay crear** |
| Clientes | paginación por página (`page`, `size`), filtros nombre y teléfono, crear cliente | paginación por **cursor** (`limit`, `cursor`, `q`), lista negra aparte, anonimizar; **no hay crear** |
| Catálogo | `label` + `price`, `PUT` | `/admin/services`: `code`, `name`, `price`, `durationMinutes`, `active`; `PATCH`, sin borrar |
| Usuarios | username, nombre, apellido, teléfono, roles[] | email, `fullName`, `role`, `active`, `mustChangePassword`; cursor; `reset-password` |
| Asistente (chat) | pantalla completa con créditos y voz | el bot vive en WhatsApp; no hay API de chat para el panel |
| Notificaciones push | `/api/v1/push` | no existe |
| Sesiones y solicitudes de recuperación | pantallas completas | no existen |

## 3. Lo que el backend ya ofrece y el frontend no tiene

- Horarios de apertura por día (`/admin/hours`) y bloqueos de tiempo (`/admin/time-blocks`).
- Perfil de la tienda (`/admin/settings`, `PATCH /profile`) y ajustes técnicos (`PATCH /technical`, solo SUPERADMIN).
- Disponibilidad que ofrecería el bot (`/admin/availability?date&service`).
- Lista negra (`/admin/blacklist`): listar, bloquear, quitar.
- Solo SUPERADMIN: usuarios, `/admin/system/health`, `/admin/system/ai-usage`, auditoría de login y de lista negra.

## 4. Decisiones que propongo (confírmalas o cámbialas)

1. **Mismo origen con `/api`.** Caddy sirve el frontend y manda `/api/*` al backend quitando el prefijo. En dev, `proxy.conf.json` de Angular hace lo mismo.
   Motivo: el CSRF funciona con la cookie `XSRF-TOKEN` que el JavaScript debe **leer**; con el API en otro subdominio no podría leerla.
   Así tampoco hay CORS. Consecuencia a verificar: la cookie de refresh tiene `Path=/auth`; detrás de `/api` hay que configurarla como `/api/auth`
   (existe el ajuste `cookie.refresh-path`).
2. **Un solo negocio.** Hoy el backend no es multi-tenant. "Superadmin de la plataforma" = el rol `SUPERADMIN` de ese negocio (usuarios, ajustes técnicos, salud, auditoría).
   Si más adelante quieres varios negocios, es un cambio de backend aparte.
3. **Roles en lugar de permisos.** `permissions[]` desaparece; los guards y la directiva `hasPermission` pasan a mirar `role`.
4. **Crear citas y clientes desde el panel**: el backend no lo tiene. Fase 3 pregunta si se agrega `POST /admin/appointments` (y crear cliente) o se quita ese formulario.
5. **Se quitan**: asistente (chat, voz, créditos), push, registro, código de un solo uso, recuperación por solicitud, sesiones de usuario.

## 5. Fases (cada una termina con build verde y un commit)

### Fase 0: base limpia (hecha)
- Commit del frontend tal cual (línea base) y renombrar de `diamond-ng` al nombre real.
- Quitar `feature/assistant`, push, registro, verify-code, create-password, recovery, sesiones y solicitudes de recuperación, y sus rutas, specs y menús.
- `environment*.ts`: `apiBaseUrl` vacío + prefijo `/api`; `proxy.conf.json` para dev; quitar `/v1`.
- Verificar: `npx ng build` sin errores.

### Fase 1: sesión y seguridad (hecha)
- `AuthUserDto` y `SessionService` al nuevo `user`; login por email; refresh seguido de `/auth/me`; CSRF contra `/auth/csrf`.
- Pantalla de cambio de contraseña obligatoria cuando `mustChangePassword` es true.
- Guards y menú por rol (`ADMIN` / `SUPERADMIN`); reemplazar `PERMISSIONS`.
- Probar en el navegador contra el backend local con `APP_CSRF_ENABLED=true` y `APP_TOKENS_IN_BODY=false`.

### Fase 2: el negocio (rol ADMIN)
- **Agenda**: el calendario consume `/admin/agenda`; convertir Instant a la zona de la tienda; el mes pide ≤31 días (la cuadrícula de 42 se parte en dos llamadas o se acota).
- **Detalle de cita**: completar, no-show y cancelar con motivo y nota.
- **Clientes**: cursor y `q`, detalle con citas recientes, lista negra (bloquear, quitar, listar), anonimizar.
- **Servicios**: lista, alta, edición (`PATCH`), activar o desactivar; duración y código.
- **Horarios y bloqueos**: pantalla nueva.
- **Perfil de la tienda**: pantalla nueva.
- Inicio (`home`): resumen del día con la agenda de hoy.

### Fase 3: crear citas desde el panel (hecha, opción A)
- Opción A: agregar al backend `POST /admin/appointments` (reutiliza `BookingService` con `customerId` nulo, con disponibilidad de `/admin/availability`) y alta de cliente por teléfono.
- Opción B: quitar el formulario de alta del frontend; las citas solo nacen por WhatsApp.
- Resultado: `POST /admin/appointments` (cliente por teléfono y nombre, reserva y confirma en una transacción con las reglas del bot) y botón "Nueva cita" en el calendario con los horarios libres de `/admin/availability`. Probado en navegador. Sin crear clientes sueltos: el cliente nace con su primera cita.

### Fase 4: superadmin
- **Usuarios**: lista por cursor, crear con contraseña temporal, activar o desactivar, restablecer contraseña.
- **Ajustes técnicos**, **salud del sistema**, **uso de IA** y **auditoría** (login y lista negra).
- Menú y rutas visibles solo para `SUPERADMIN`.
- Resultado: `/users` (lista por cursor, alta con contraseña temporal generada en el navegador, editar nombre y rol, activar o desactivar, restablecer contraseña; no te puedes desactivar ni cambiar el rol a ti mismo) y `/system` (estado, uso de IA, formulario de ajustes técnicos y auditoría de accesos y de lista negra con filtro y "Cargar más"). Probado en navegador como superadmin.

### Fase 5: publicación (hecha en lo técnico: falta desplegar en el servidor real)
- Resultado: `docker/caddy/Dockerfile` compila el panel y lo mete en Caddy; `Caddyfile` sirve el panel, manda `/api/*` (sin prefijo), `/webhooks/*` y `/actuator/health/*` a la app; `refresh-path=/api/auth` en `application-prod.yaml`; workflow `frontend.yml` (build, tests, `npm audit`, imagen) y Dependabot npm. Plan original:
- `ng build` de producción servido por Caddy desde `docker/compose.prod.yaml` (`/api/*` hacia la app, el resto al `index.html`).
- `refresh-path` de la cookie ajustado; `HOST_CORS` vacío (mismo origen).
- Frontend en `dependabot.yml` (npm) y `npm audit` / OSV en el CI.
- Documentar en `README.md`, `docs/runbook_java.md` y `docker/PROD_LIGHTSAIL.txt`.

## 6. Cómo verificamos
- Cada fase: `npx ng build` y solo los specs de lo que se tocó; la suite completa una vez al final.
- Flujo real en el navegador (login, cambio de contraseña, agenda, cancelar con motivo) contra el backend local con CSRF activo.
- Los specs de lo que se elimine se borran con ello; los de interceptores y guards se actualizan.

## 7. Riesgos
- Cookie de refresh con ruta distinta detrás del proxy (decisión 1): se prueba en la Fase 1, antes de construir encima.
- La plantilla trae contenido de otro producto (landing, términos, privacidad): revisar y reescribir antes de publicar.
- Conversión de zona horaria en el calendario: el backend manda UTC; los días de la agenda ya vienen agrupados por la zona de la tienda.

## 8. Notas de la Fase 1 (probado en navegador contra el backend local)

- La cookie de refresh sale con `Path=/auth`; detrás del proxy `/api` el navegador no la manda a `/api/auth/refresh` (401). Se corrige con la propiedad
  `app.web-security.cookie.refresh-path=/api/auth`: en `backend/.env` (formato de propiedad, no variable de entorno) y, en el servidor, con la variable
  `APP_WEBSECURITY_COOKIE_REFRESHPATH=/api/auth` (pendiente en `docker/compose.prod.yaml`, Fase 5).
- Para probar el flujo del navegador en local: backend con `APP_CSRF_ENABLED=true APP_TOKENS_IN_BODY=false` y `npx ng serve` (proxy `/api`).
- Verificado: login por email con CSRF, redirección a cambio de contraseña con contraseña temporal, restaurar sesión al recargar (refresh + `/auth/me`),
  logout, y que una ruta protegida sin sesión manda a `/auth/login`.
- Limitación conocida: `POST /auth/change-password` con el token de acceso vencido (15 min) no se reintenta tras un refresh (una contraseña actual
  incorrecta también responde 401 y no debe cerrar la sesión).
