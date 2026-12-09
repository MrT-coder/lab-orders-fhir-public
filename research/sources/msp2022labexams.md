# msp2022labexams

- Full reference: see refs.bib
- Type: primary (official open data, MSP/DNEAIS)
- Status: unverified (agent read only the landing page and the dictionary text via `strings`; owner has not checked; data file and PM_2020 NOT opened)
- Read by: agent (2026-11-09)
- Access: https://datosabiertos.gob.ec/dataset/https-almacenamiento-msp-gob-ec-index-php-s-gwzmgbhe7hfbozz

## Key claims

1. Dataset "MSP_Examenes de laboratorio": created 2021-08-31, updated 2022-12-20; license CC-BY; publisher MSP, Dirección Nacional de Estadística y Análisis de Información de Salud (DNEAIS). (dataset page)
2. Data dictionary "MSP_DD_Laboratorio_2020" describes counts of exams performed in MSP establishments, with one aggregate field `Exa_lab` for laboratory exams plus separate counts for imaging, therapies, etc. (dictionary text)
3. No code system (LOINC or other) appears in the dictionary text read.

## Relevance to RQs

- RQ1/RQ2: possible evidence that national open data publish no per-test or coded laboratory information (only if the data file confirms it).
- Not suitable to seed a synthetic exam catalog (no exam names).

## Limits or caveats

- Only 2020 data in MSP establishments; title says 2020 but page says updated 2022.
- Dictionary read with `strings`: partial, accents dropped, a few leading fields may be missing.
- Data file `MSP_Exámenes de laboratorio_2020` and metadata `MSP_LABORATORIO_PM_2020.xlsx` not inspected.
