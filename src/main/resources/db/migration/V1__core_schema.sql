CREATE FUNCTION fn_prevent_append_only_mutation() RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'La tabla % es de solo inserción', TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;

CREATE TABLE locations (
    id             UUID PRIMARY KEY,
    parent_id      UUID REFERENCES locations(id),
    code           VARCHAR(50)  NOT NULL,
    name           VARCHAR(150) NOT NULL,
    location_type  VARCHAR(20)  NOT NULL
                   CHECK (location_type IN ('SITE','BUILDING','FLOOR','ROOM','WAREHOUSE','DATA_CENTER')),
    is_stockroom   BOOLEAN NOT NULL DEFAULT FALSE,
    active         BOOLEAN NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ NOT NULL,
    updated_at     TIMESTAMPTZ NOT NULL,
    created_by     UUID NOT NULL,
    updated_by     UUID NOT NULL
);
CREATE UNIQUE INDEX uq_locations_code_active ON locations (code) WHERE active;
CREATE INDEX idx_locations_parent ON locations (parent_id);

CREATE TABLE departments (
    id          UUID PRIMARY KEY,
    code        VARCHAR(50)  NOT NULL,
    name        VARCHAR(150) NOT NULL,
    active      BOOLEAN NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL,
    created_by  UUID NOT NULL,
    updated_by  UUID NOT NULL
);
CREATE UNIQUE INDEX uq_departments_code_active ON departments (code) WHERE active;

CREATE TABLE positions (
    id             UUID PRIMARY KEY,
    department_id  UUID NOT NULL REFERENCES departments(id),
    code           VARCHAR(50)  NOT NULL,
    name           VARCHAR(150) NOT NULL,
    active         BOOLEAN NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ NOT NULL,
    updated_at     TIMESTAMPTZ NOT NULL,
    created_by     UUID NOT NULL,
    updated_by     UUID NOT NULL,
    CONSTRAINT uq_positions_id_department UNIQUE (id, department_id)
);
CREATE UNIQUE INDEX uq_positions_code_active ON positions (code) WHERE active;
CREATE INDEX idx_positions_department ON positions (department_id);

CREATE TABLE employees (
    id               UUID PRIMARY KEY,
    employee_number  VARCHAR(50)  NOT NULL,
    first_name       VARCHAR(100) NOT NULL,
    last_name        VARCHAR(100) NOT NULL,
    email            VARCHAR(180) NOT NULL,
    department_id    UUID NOT NULL REFERENCES departments(id),
    position_id      UUID NOT NULL,
    location_id      UUID NOT NULL REFERENCES locations(id),
    active           BOOLEAN NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ NOT NULL,
    updated_at       TIMESTAMPTZ NOT NULL,
    created_by       UUID NOT NULL,
    updated_by       UUID NOT NULL,
    CONSTRAINT fk_employee_position FOREIGN KEY (position_id, department_id)
        REFERENCES positions (id, department_id)
);
CREATE UNIQUE INDEX uq_employees_number_active ON employees (employee_number) WHERE active;
CREATE UNIQUE INDEX uq_employees_email_active ON employees (LOWER(email)) WHERE active;
CREATE INDEX idx_employees_location ON employees (location_id);
CREATE INDEX idx_employees_department ON employees (department_id);

CREATE TABLE users (
    id             UUID PRIMARY KEY,
    employee_id    UUID REFERENCES employees(id),
    email          VARCHAR(180) NOT NULL,
    password_hash  VARCHAR(100) NOT NULL,
    active         BOOLEAN NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ NOT NULL,
    updated_at     TIMESTAMPTZ NOT NULL,
    created_by     UUID NOT NULL,
    updated_by     UUID NOT NULL
);
CREATE UNIQUE INDEX uq_users_email_active ON users (LOWER(email)) WHERE active;
CREATE UNIQUE INDEX uq_users_employee_active ON users (employee_id) WHERE active;

CREATE TABLE roles (
    id           UUID PRIMARY KEY,
    code         VARCHAR(60)  NOT NULL,
    name         VARCHAR(120) NOT NULL,
    description  VARCHAR(300),
    active       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMPTZ NOT NULL,
    updated_at   TIMESTAMPTZ NOT NULL,
    created_by   UUID NOT NULL,
    updated_by   UUID NOT NULL
);
CREATE UNIQUE INDEX uq_roles_code_active ON roles (code) WHERE active;

CREATE TABLE permissions (
    id           UUID PRIMARY KEY,
    code         VARCHAR(100) NOT NULL UNIQUE,
    module       VARCHAR(50)  NOT NULL,
    description  VARCHAR(300) NOT NULL
);

CREATE TABLE role_permissions (
    role_id        UUID NOT NULL REFERENCES roles(id),
    permission_id  UUID NOT NULL REFERENCES permissions(id),
    PRIMARY KEY (role_id, permission_id)
);

CREATE TABLE user_roles (
    id                 UUID PRIMARY KEY,
    user_id            UUID NOT NULL REFERENCES users(id),
    role_id            UUID NOT NULL REFERENCES roles(id),
    scope_type         VARCHAR(10) NOT NULL
                       CHECK (scope_type IN ('GLOBAL','LOCATION','OWN','ASSIGNED')),
    scope_location_id  UUID REFERENCES locations(id),
    created_at         TIMESTAMPTZ NOT NULL,
    created_by         UUID NOT NULL,
    CONSTRAINT chk_user_role_scope CHECK ((scope_type = 'LOCATION') = (scope_location_id IS NOT NULL)),
    CONSTRAINT uq_user_role_scope UNIQUE NULLS NOT DISTINCT (user_id, role_id, scope_type, scope_location_id)
);

CREATE TABLE access_tokens (
    id          UUID PRIMARY KEY,
    user_id     UUID NOT NULL REFERENCES users(id),
    token_hash  CHAR(64) NOT NULL UNIQUE,
    expires_at  TIMESTAMPTZ NOT NULL,
    revoked_at  TIMESTAMPTZ,
    client_ip   VARCHAR(45),
    created_at  TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_access_tokens_user_active ON access_tokens (user_id) WHERE revoked_at IS NULL;

CREATE TABLE login_attempts (
    email_normalized  VARCHAR(180) NOT NULL,
    client_ip         VARCHAR(45)  NOT NULL,
    failed_count      INTEGER NOT NULL CHECK (failed_count > 0),
    last_failed_at    TIMESTAMPTZ NOT NULL,
    locked_until      TIMESTAMPTZ,
    PRIMARY KEY (email_normalized, client_ip)
);

CREATE TABLE audit_logs (
    id             UUID PRIMARY KEY,
    trace_id       UUID NOT NULL,
    module         VARCHAR(30) NOT NULL,
    action         VARCHAR(80) NOT NULL,
    entity_type    VARCHAR(80) NOT NULL,
    entity_id      UUID,
    actor_user_id  UUID,
    client_ip      VARCHAR(45),
    outcome        VARCHAR(10) NOT NULL CHECK (outcome IN ('SUCCESS','DENIED','FAILURE')),
    details        JSONB NOT NULL DEFAULT '{}'::jsonb,
    occurred_at    TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_audit_logs_entity ON audit_logs (entity_type, entity_id);
CREATE INDEX idx_audit_logs_occurred_at ON audit_logs (occurred_at DESC);

CREATE TRIGGER trg_audit_logs_immutable
BEFORE UPDATE OR DELETE ON audit_logs
FOR EACH ROW EXECUTE FUNCTION fn_prevent_append_only_mutation();
