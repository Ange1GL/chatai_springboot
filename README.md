# chatai_springboot

Agenda de citas con asistente de WhatsApp para un negocio: backend Spring Boot (`backend/`), panel Angular (`frontend/`) y la configuración de contenedores (`docker/`).

## Desarrollo local

Requisitos: JDK 25, Node 22, Docker.

```powershell
docker compose -f docker/compose.yaml up -d        # PostgreSQL local (solo desarrollo)
cd backend; ./mvnw spring-boot:run                   # API en http://localhost:8082
cd frontend; npm ci; npx ng serve                    # panel en http://localhost:4200
```

`ng serve` manda `/api/*` al backend (`frontend/proxy.conf.json`, quita el prefijo `/api`), así que el panel y la API comparten origen igual que en producción. Para que la cookie de refresco viaje a `/api/auth`, el `.env` del backend lleva `app.web-security.cookie.refresh-path=/api/auth` (ver `backend/.env.example`).

## Producción (un solo servidor)

`docker/compose.prod.yaml` levanta PostgreSQL, las migraciones (Flyway), la app y Caddy. Caddy compila y sirve el panel y reenvía `/api/*` a la app, todo bajo un solo dominio con HTTPS automático.

```powershell
cd docker
cp .env.prod.example .env.prod      # llena los valores (APP_DOMAIN, secretos)
docker compose --env-file .env.prod -f compose.prod.yaml up -d --build
```

Guía completa (Lightsail, DNS, respaldos, actualizar): `docker/PROD_LIGHTSAIL.txt`. Operación: `docs/runbook_java.md`.

## Documentación

- `docs/frontend_integration_plan.md`: cómo se conectó el panel con el backend, por fases.
- `docs/auth_cookies_csrf_java.md`: sesión por cookies HttpOnly y CSRF.
- `docs/development_plan.md`, `docs/test.md`: plan y pruebas del backend.
