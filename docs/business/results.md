# Resultados de la simulación de costos (5 de dic de 2026, app local, llave real de DeepSeek, WhatsApp falso)

Archivos crudos: `docs/business/runs/*.json`. Script: `scripts/cost-sim/simulate.mjs`. Consultas: `token_queries.sql`.
Los precios de abajo son los SUPUESTOS por el script (0.30 USD entrada / 1.20 USD salida por millón de tokens), no lo que cobró DeepSeek.

## Qué se corrió

| Corrida | Clientes | Confirmadas | Turnos de IA | Tokens entrada / salida | Costo a precios supuestos |
|---|---|---|---|---|---|
| smoke-1 | 3 | 3 | 1 | 2.6k / 70 | 0.0009 USD |
| day-1 (textos fáciles) | 20 | 20 | 1 | 2.6k / 56 | 0.0009 USD |
| day-2-hard (textos que las reglas no leen) | 20 | 20 | 9 | 27.6k / 2.8k | 0.0117 USD |
| month-1 (520 clientes, todos a la vez) | 520 | 138 | 62 | 144k / 7.4k | 0.052 USD |
| offtopic-1 (groseros, número equivocado, reclamos, basura) | 30 | 0 | 214 | 612k / 30.5k | 0.220 USD |
| **Total** | 593 | | 287 | 789k / 41k | **0.286 USD** |

## Hallazgos

1. **El cobro real de DeepSeek es mucho menor que el precio supuesto.** El saldo del panel pasó de 3.92 a 3.89 (unos 0.03 USD; el panel
   redondea a centavos) mientras `ai_usage` registró 789k + 41k tokens, que a los precios supuestos son 0.29 USD. El precio real por token es
   unas 8 a 10 veces menor (probablemente por el prefijo del prompt en caché y la tarifa fuera de hora pico). Hay que confirmarlo con una
   corrida más grande antes de confiar en ello.
2. **Los clientes normales casi no necesitan la IA.** El 87% de las conversaciones nunca la tocó; las reglas fijas leen casi todo el texto.
   Un turno de IA cuesta 1.3k-4.6k tokens de entrada (unos 2.6k son el prompt y las herramientas, fijos) y 50-800 de salida.
3. **Los clientes groseros o fuera de tema son los caros**: cada mensaje llega al modelo (unos 7 turnos de IA por cliente así, ~0.007 USD a
   precios supuestos). El límite diario (200k tokens, unos 0.06 USD) acota cualquier ataque muy por debajo del presupuesto mensual.
4. **El bot se porta bien**: se mantuvo en el tema de reservas, no apartó horarios, no prometió nada; 135 de 151 respuestas fueron "no puedo
   ayudar" y 1 fue descartada por el filtro de salida. A los reclamos responde "Solo puedo ayudarte a agendar tu cita". NO hay aviso ni
   traspaso al dueño (RN-34 sigue solo propuesto).
5. **CAPACIDAD (la preocupación del dueño): un barbero se llena.** 382 de 520 clientes recibieron "Por ahora no tengo horarios disponibles"
   (138 agendaron). Los días llenos quedan al 80-95% (unas 15-17 citas en 600 minutos abiertos). El bot ofrece solo los próximos **14 días**
   (`DAYS_AHEAD = 14` en `ConversationService`), aunque RN-18 dice 30: caben unas 190 citas antes de decir "no hay horarios". En la vida real
   pasan los días y se abren nuevos, así que el régimen estable es de unas 15-17 citas por día laboral, unas 400-430 al mes. Un negocio con
   20 solicitudes al día rechazaría a cerca del 20%.
6. **Mensajes**: 5.7 mensajes del bot por conversación, 3.2 listas o botones por cada mensaje de texto.

## Límites de esta prueba

- Todos los clientes llegaron a la vez (sin que pasen los días), así que el resultado de capacidad es el peor caso; los números de régimen
  estable de arriba son los justos.
- Mis textos "difíciles" son inventados; los clientes reales sorprenderán. Volver a correr las consultas en el QA real tras una semana.
- La tarifa de Meta para México no se confirmó.
