# Precios (actualizado con la simulación medida del 5 de dic de 2026; ver `results.md`)

Tipo de cambio usado: 217 MXN son unos 12 USD, o sea unos 18 MXN por dólar. La tarifa de Meta para México sigue SIN confirmar.

## Costo mensual por cliente (lado del software)

| Concepto | MXN | Base |
|---|---|---|
| Infraestructura | 217 (quizá 317) | dueño del proyecto |
| Tokens de DeepSeek, mes típico | 5-10 | medido: 520 conversaciones = unos 0.05-0.20 USD a precios supuestos; el cobro real de DeepSeek fue 8-10 veces menor |
| Tokens de DeepSeek, techo de presupuesto | 90 (5 USD) | tu propio límite; un cliente grosero costó unos 0.007 USD |
| Procesador de pagos (~4%) | 14-24 | estimado |
| Mensajes de Meta | 0 para ti: el cliente paga a Meta directo | documentación de Meta (un Tech Provider no tiene línea de crédito) |

Los tokens no son el riesgo del negocio: aun un mes muy malo queda debajo del techo de 5 USD. El límite diario (200,000 tokens, unos 0.06 USD)
ya frena un ataque. Consérvalo y, si quieres, agrega después un contador mensual.

## Margen por precio (infraestructura 217, tokens 10, comisión de cobro 4%)

| Precio | Te queda por cliente | Si la infraestructura es 317 |
|---|---|---|
| 350 | ~109 | ~9 |
| 400 | ~157 | ~57 |
| 500 | ~253 | ~153 |
| 600 | ~349 | ~249 |

No se cuenta tu tiempo de soporte. A 350 el margen es demasiado delgado; 400 es el precio más bajo que se siente cómodo. Si un servidor puede
atender a varios clientes, la infraestructura se reparte y el margen crece (requiere cambios de código: hoy la app es de un solo negocio).

## Lo que el cliente realmente recibe (el argumento para 400-600)

- Un barbero cubre unas 15-17 citas por día laboral, unas 400-430 al mes. Con los precios de ejemplo (150 / 100 / 220, promedio ~160) son unos
  65,000 MXN en reservas al mes. El software a 500 MXN es menos del 1% de eso.
- El bot contesta de noche y mientras el dueño corta el pelo: el dueño no necesita estar para agendar.

## Advertencia de capacidad para decir antes de vender

Con 20 solicitudes al día un barbero se llena: aproximadamente 1 de cada 5 clientes recibe "no hay horarios". Es un buen problema (hay demanda),
pero dilo desde el principio: el plan es para un negocio de UNA silla. Dos barberos no está soportado hoy (una sola agenda, un solo dueño).
Además: el bot solo ofrece los próximos 14 días (RN-18 dice 30); hay que decidir cuál es el correcto.

## Meta (lo paga el cliente, tarifa sin verificar)

1,000 mensajes de servicio gratis por número de teléfono al mes desde el 1 de oct de 2026; después, una tarifa por mensaje (México: unos
0.0085 USD según un tercero). Medido: unos 5.7 mensajes del bot por conversación, unos 6-9 por cita. Con unas 425 citas al mes son unos
2,800 mensajes: ~1,800 de pago, ~15 USD, ~275 MXN al mes en la tarjeta del cliente. Un negocio con menos de ~150 citas al mes no paga nada.

## Posición sugerida

| Plan | Precio | Para quién |
|---|---|---|
| Básico | 400 MXN | hasta ~150 citas al mes (dentro de los mensajes gratis de Meta) |
| Completo | 500-600 MXN | una silla a capacidad, ~425 citas |

El cliente paga a Meta por separado. Cobrar 350 solo tiene sentido si la infraestructura se comparte entre clientes.

## Pendiente

- Confirmar en la tabla de tarifas de Meta el precio de mensajes de servicio para México.
- Los precios de competidores están en `competitors.md`: 400-600 MXN cabe entre el complemento de IA de Fresha (525) y Aurora (3,200).
  Decidir si el precio incluye IVA.
- Volver a medir en el QA real después de una semana con clientes reales (consultas en `token_queries.sql`).
- Decidir: aviso al dueño por reclamos (RN-34), ventana de 14 o 30 días, contador mensual de tokens.
