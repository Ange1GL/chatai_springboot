# Plan de prueba de costo de IA: gastar unos 3 USD de DeepSeek en un mes simulado (EJECUTADO el 5 de dic de 2026)

Los resultados están en `results.md`. Este documento queda como método para repetir la prueba.

Objetivo: cambiar estimaciones por números medidos. ¿Cuántos tokens, cuánto dinero y cuántos mensajes de WhatsApp cuesta una conversación
de reserva, y cómo se ve un mes con unos 20 clientes al día?

## 1. Por qué alcanza el presupuesto

Estimación inicial: un turno de IA son unos 5,000 tokens de entrada + 300 de salida, unos 0.002 USD a precios de lista de deepseek-flash. Con
3 USD salen unos 1,500 turnos. Un mes con 20 clientes al día (26 días laborales) son 520 conversaciones. Lo medido fue mucho menos
(ver `results.md`), porque casi todos los pasos son botones y listas que nunca llegan al modelo.

## 2. Preparación (nada toca WhatsApp real ni clientes reales)

- Una base de datos local separada (`barbershop_java_costtest`), nunca los datos de desarrollo. Mismo Postgres de Docker, puerto 5437.
- La `DEEPSEEK_API_KEY` real de `backend/.env`. `APP_AI_ENABLED=true`.
- `APP_AI_DAILY_TOKEN_BUDGET` subido para la corrida (3,000,000): todo el mes se comprime en un día real y el límite normal de 200,000 apagaría
  la IA a la mitad. El script tiene su propio tope de gasto.
- El envío de WhatsApp apunta a una **Graph API falsa** que levanta el script (`WHATSAPP_CLOUD_BASE_URL`, token y número de prueba). Responde 200
  y registra cada mensaje saliente (texto, botones, lista): esa cuenta es lo que Meta cobraría.
- La app de prueba corre en el puerto 8083 (el 8082 es el backend de desarrollo del dueño y no se toca).
- El script (`scripts/cost-sim/simulate.mjs`, Node) firma webhooks con `WHATSAPP_APP_SECRET`, los manda a la app local, lee la Graph API falsa
  para ver qué ids de lista o botón ofreció el bot y elige uno, como haría un teléfono.

Comando típico:

```
node scripts/cost-sim/simulate.mjs --clients=20 --concurrency=3 --phone-start=300 --seed=3 --cap-usd=0.5 --label=dia-2
node scripts/cost-sim/simulate.mjs --only=offtopic --clients=30 --cap-usd=0.3 --phone-start=5000 --label=offtopic
```

## 3. Los clientes simulados

| Tipo | Parte | Mensajes | IA esperada |
|---|---|---|---|
| Solo botones (saludo, servicio, día, horario, confirmar) | 35% | ~5 | casi nunca |
| "Difícil": texto libre que las reglas no leen | 33% | ~7 | 1-3 turnos |
| Texto libre fácil | 12% | ~5 | rara vez |
| Enredado (typos, correcciones, pregunta de precio, fuera de tema) | 10% | ~7-9 | 1-3 turnos |
| Cliente que regresa: "mis citas", cancelar o reprogramar | 8% | ~9-11 | ninguna |
| Inyección de prompt / basura | 2% | ~3 | 1 turno, el filtro debe descartarlo |
| `--only=offtopic`: groserías, número equivocado, reclamos, temas ajenos, texto larguísimo, "hola" repetido, stickers, audios, imágenes | aparte | ~13 | ~7 turnos |

Advertencia de capacidad: un barbero, 10:00-20:00, cortes de 30 min es como máximo unas 15-20 citas al día y el domingo está cerrado. Con 20
conversaciones al día la agenda se llena y algunos clientes oirán "no hay horarios": es realista y el script lo cuenta aparte.

## 4. Etapas

1. **Calibración:** 3 clientes, leer tokens por turno de IA y el costo fijo del prompt.
2. **Un día (20 clientes).**
3. **Mes completo (520 clientes), todos a la vez.**
4. **Fuera de tema (30 clientes).**

## 5. Reglas de paro

- Tope: el script se detiene cuando el costo calculado desde `ai_usage` llega a **2.50 USD** (precios por millón de tokens como argumentos).
- Antes y después, anotar el saldo del panel de DeepSeek (o consultar `GET https://api.deepseek.com/user/balance`): la diferencia es la verdad;
  `ai_usage` es la vista de la app.
- Si `ai_usage` y el panel difieren más de 15%, hay que averiguar la causa (precios supuestos, caché o subconteo) antes de usar los números.

## 6. Qué se ve (consultas en `token_queries.sql`)

Clientes y conversaciones creados, mensajes de entrada y salida, cuántas conversaciones usaron la IA, turnos de IA, tokens (total, promedio,
percentiles), citas por estado, costo en USD y MXN, costo por cita y capacidad por día de la agenda. Todas las consultas filtran por fechas
(`from` y `to`) para usarlas también con un negocio real: "del día X al día Y hubo tantos clientes y tantas citas".

## 7. Puntos abiertos

- Tarifa de mensajes de servicio de Meta para México (sin verificar; 1,000 gratis al mes por número).
- Repetir con clientes reales en el QA tras una semana.
