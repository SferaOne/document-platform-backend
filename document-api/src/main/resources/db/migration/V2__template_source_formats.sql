-- Keep JSON layout snapshots and their digests intact. Format belongs to each revision.
ALTER TABLE document_template_draft
    ADD COLUMN source_format text NOT NULL DEFAULT 'json',
    ADD COLUMN source_text text,
    ADD CONSTRAINT draft_source_format_check CHECK (
        (source_format = 'json' AND source_text IS NULL)
        OR (source_format IN ('pmd', 'typst') AND source_text IS NOT NULL
            AND source_text ~ '[^[:space:]]' AND NOT (payload ? 'layout'))
    );

ALTER TABLE document_template_version
    ADD COLUMN source_format text NOT NULL DEFAULT 'json',
    ADD COLUMN source_text text,
    ADD CONSTRAINT version_source_format_check CHECK (
        (source_format = 'json' AND source_text IS NULL)
        OR (source_format IN ('pmd', 'typst') AND source_text IS NOT NULL
            AND source_text ~ '[^[:space:]]' AND NOT (payload ? 'layout'))
    );
