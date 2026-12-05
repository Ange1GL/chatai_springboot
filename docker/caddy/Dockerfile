# syntax=docker/dockerfile:1
# Imagen de Caddy que lleva dentro el panel Angular ya compilado. Contexto de build: la raíz del repositorio
# (compose.prod.yaml: context ".." + dockerfile docker/caddy/Dockerfile).

# ---- build del panel ------------------------------------------------------------------------------------------------
FROM node:25-alpine AS panel
WORKDIR /panel
COPY frontend/package.json frontend/package-lock.json ./
# "ci" instala exactamente lo del lockfile; esta capa se reutiliza mientras no cambien las dependencias
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npx ng build --configuration production

# ---- Caddy ----------------------------------------------------------------------------------------------------------
FROM caddy:2-alpine
COPY --from=panel /panel/dist/diamond-ng/browser /srv
COPY docker/caddy/Caddyfile /etc/caddy/Caddyfile
