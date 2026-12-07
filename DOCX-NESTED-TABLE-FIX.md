# DOCX nested tables: follow-up correction

Failure: `DOCX_NESTED_TABLE_INSERT_FAILED` in CellTarget.addTable.

The previous implementation called `XWPFTableCell.insertNewTbl(XmlCursor)` and explicitly threw when POI returned null. The new implementation attaches a `CTTbl` directly to the owning `CTTc` and wraps it in `XWPFTable`, without cursor insertion. This is intended to prevent both null insertion and XMLBeans orphaning. It preserves table rows/columns and allows nested table renderers to work through the existing BlockTarget interface.

**Important:** Compilation and runtime rendering were not verified in this environment. Check with POI 5.4.1, render scenario-20-no-yaml-aliases, inspect generated DOCX's `word/document.xml` for two `w:tbl` nested under the two cells of each horizontal container, and check output in Word/LibreOffice.
