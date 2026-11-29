-- Runs ONCE, when the postgres_data volume is created empty (docker-entrypoint-initdb.d). It does nothing on an existing volume.
-- compose.yaml creates "barbershop" (the NestJS backend); this adds the Java backend's own database so the two migration histories never mix.
SELECT 'CREATE DATABASE barbershop_java OWNER admin'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'barbershop_java')\gexec
