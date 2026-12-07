# Проверки M6/M7

JSON Schema Draft 2020-12 проверена библиотекой jsonschema.

- 29-insured-accident-act: schema valid
- 30-mortgage-property-policy: schema valid
- 31-json-control-flow: schema valid
- 32-landscape-table: schema valid
- 33-conditional-layout: schema valid
- 34-dynamic-table: schema valid
- 35-reusable-fragments: schema valid
- 36-multipage-table: schema valid
- 37-typography: schema valid
- 38-paragraph-styles: schema valid
- 39-table-styles: schema valid
- 40-containers: schema valid
- 41-validation: schema valid
- 42-combined-styles-dynamic: schema valid
- 43-invalid-style: schema errors: 1
- 44-invalid-column: schema errors: 1
- 45-invalid-colspan: schema valid
- 46-invalid-component: schema errors: 1
- 47-invalid-overflow: schema valid
- 48-invalid-branch: schema errors: 1
- 49-expanded-typography: schema valid

Внимание: негативные 45/47 являются семантическими ошибками, которые принципиально не ловит JSON Schema. Java-сборка и реальный рендеринг в этой среде не выполнены (Gradle unavailable, wrapper jar отсутствует).
