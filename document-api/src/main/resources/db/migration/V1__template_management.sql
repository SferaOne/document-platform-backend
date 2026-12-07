-- M8: template identity, mutable working copy, immutable publication history.
CREATE TABLE document_template (
 id uuid PRIMARY KEY,
 code varchar(120) NOT NULL UNIQUE,
 name varchar(255) NOT NULL,
 description text,
 active_version_id uuid,
 lock_revision bigint NOT NULL DEFAULT 0,
 created_at timestamptz NOT NULL DEFAULT now(),
 updated_at timestamptz NOT NULL DEFAULT now(),
 deleted_at timestamptz
);
CREATE TABLE document_template_draft (
 template_id uuid PRIMARY KEY REFERENCES document_template(id),
 payload jsonb NOT NULL,
 revision bigint NOT NULL DEFAULT 0,
 updated_at timestamptz NOT NULL DEFAULT now(),
 CHECK (jsonb_typeof(payload) = 'object')
);
CREATE TABLE document_template_version (
 id uuid PRIMARY KEY,
 template_id uuid NOT NULL REFERENCES document_template(id),
 version_number bigint NOT NULL CHECK(version_number > 0),
 payload jsonb NOT NULL,
 content_sha256 char(64) NOT NULL,
 comment text,
 created_by varchar(255),
 created_at timestamptz NOT NULL DEFAULT now(),
 CONSTRAINT uq_template_version_number UNIQUE (template_id, version_number),
 CONSTRAINT uq_template_version_identity UNIQUE (template_id, id),
 CHECK (jsonb_typeof(payload) = 'object')
);
ALTER TABLE document_template ADD CONSTRAINT fk_active_template_version
 FOREIGN KEY (id, active_version_id)
 REFERENCES document_template_version (template_id, id);
CREATE INDEX idx_template_version_history ON document_template_version(template_id,version_number DESC);
-- Enforce append-only published snapshots even for direct SQL clients.
CREATE FUNCTION reject_template_version_mutation() RETURNS trigger AS $$
BEGIN
 RAISE EXCEPTION 'TEMPLATE_VERSION_IMMUTABLE' USING ERRCODE = '23514';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER template_version_immutable BEFORE UPDATE OR DELETE ON document_template_version
 FOR EACH ROW EXECUTE FUNCTION reject_template_version_mutation();
