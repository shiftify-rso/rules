REVOKE CONNECT ON DATABASE rules FROM PUBLIC;

CREATE TABLE rules (
  org_id        uuid NOT NULL,
  id            uuid NOT NULL,
  type          text NOT NULL,
  scope         text NOT NULL CHECK (scope IN ('global', 'department')),
  department_id uuid,
  hard          boolean NOT NULL,
  weight        numeric NOT NULL DEFAULT 0 CHECK (weight >= 0),
  params        jsonb NOT NULL DEFAULT '{}'::jsonb,
  enabled       boolean NOT NULL DEFAULT true,
  created_at    timestamptz NOT NULL DEFAULT now(),
  updated_at    timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (org_id, id),
  CHECK ((scope = 'global' AND department_id IS NULL) OR
         (scope = 'department' AND department_id IS NOT NULL)),
  CHECK (hard OR weight > 0)
);
CREATE INDEX rules_effective_lookup ON rules (org_id, type, scope, department_id) WHERE enabled;
CREATE UNIQUE INDEX rules_one_global_per_type ON rules (org_id, type) WHERE scope = 'global';
CREATE UNIQUE INDEX rules_one_department_per_type ON rules (org_id, type, department_id) WHERE scope = 'department';

ALTER TABLE rules ENABLE ROW LEVEL SECURITY;
ALTER TABLE rules FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant ON rules
  USING (org_id = nullif(current_setting('app.org_id', true), '')::uuid)
  WITH CHECK (org_id = nullif(current_setting('app.org_id', true), '')::uuid);
