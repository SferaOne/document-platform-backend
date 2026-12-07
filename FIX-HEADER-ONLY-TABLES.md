# Исправление таблиц из нового шаблона

На приложенном invoice-template.json / resolved-layout.json воспроизведён PDF_RENDER_ERROR: "fo:table-body" is missing child elements.
Обе таблицы имеют одну строку и headerRows=1. Рендерер формировал пустое тело таблицы.

Исправление backend: если все строки являются заголовками, они выводятся один раз в table-body. При наличии строк тела повторяемый заголовок сохраняется. Исходный JSON не изменяется.
Исправление UI: новая таблица создаётся с headerRows=0. Повторяемый заголовок можно включить вручную.

Проверки: исходники document-model, document-composition и renderer-pdf скомпилированы javac --release 21. 20 методов JUnit @Test этих модулей выполнены отдельным reflection runner с JUnit assertions; Gradle и полный backend не запускались. На приложенном resolved-layout.json через Composer и PdfRenderer создан PDF. 8 файлов frontend-тестов прошли Node test runner. UI в браузере и DOCX не проверялись.
