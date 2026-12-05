# syntax=docker/dockerfile:1
# Flyway con las migraciones (V1..Vn) ya dentro de la imagen. Así el servidor no necesita el repositorio:
# la imagen "migrate" y la imagen "app" salen del mismo commit y llevan la misma etiqueta.
# Contexto de build: la raíz del repositorio (docker/migrate/Dockerfile.dockerignore deja pasar solo los .sql).
FROM flyway/flyway:13

COPY backend/src/main/resources/db/migration /flyway/sql
