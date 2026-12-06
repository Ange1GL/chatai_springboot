# Documentos de negocio

Todo lo relacionado con vender el bot: costos, precios, el discurso de venta y los números detrás. No son documentos técnicos (esos están en `docs/`).

| Archivo | Qué es | Estado |
|---|---|---|
| `ai_cost_test_plan.md` | Plan para gastar unos 3 USD de DeepSeek en un mes simulado y medir tokens, mensajes y costo | ejecutado (ver `results.md`) |
| `token_queries.sql` | SQL para leer el resultado (conversaciones, tokens, costo, citas, capacidad) con filtro por fechas | listo |
| `results.md` | Números medidos de la prueba (5 de dic de 2026) | hecho, datos crudos en `runs/` |
| `pricing.md` | Costos, margen y opciones de precio (350 / 400 / 500 / 600 MXN) | actualizado con lo medido |
| `competitors.md` | Precios y funciones de productos parecidos (AgendaPro, Fresha, Booksy, Square, Aurora Inbox) | investigado el 5 de dic de 2026 |
| `sales_speech.md` | Qué decirle al dueño de un negocio para que te contrate y cómo explicar el cobro de Meta | borrador |
| `../../scripts/cost-sim/simulate.mjs` | El simulador (clientes falsos + WhatsApp falso); necesita la app en el puerto 8083 y la base `barbershop_java_costtest` | listo |

Decisiones hasta ahora: el cliente paga a Meta directamente los mensajes de WhatsApp (un Tech Provider no tiene línea de crédito); el dueño
solo cobra el software; el cliente conecta su número una vez con el Embedded Signup de Meta, sin compartir su contraseña de Facebook.
