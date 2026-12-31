INSERT INTO permissions (id, code, module, description) VALUES
    (uuidv7(), 'users.manage',        'core', 'Administrar usuarios y sus roles'),
    (uuidv7(), 'roles.manage',        'core', 'Administrar roles y consultar permisos'),
    (uuidv7(), 'audit.view',          'core', 'Consultar auditoría'),
    (uuidv7(), 'organization.view',   'core', 'Consultar ubicaciones, departamentos y puestos'),
    (uuidv7(), 'organization.manage', 'core', 'Administrar ubicaciones, departamentos y puestos'),
    (uuidv7(), 'employees.view',      'core', 'Consultar empleados'),
    (uuidv7(), 'employees.manage',    'core', 'Administrar empleados');

INSERT INTO roles (id, code, name, created_at, updated_at, created_by, updated_by)
VALUES (uuidv7(), 'ADMIN', 'Administrador', NOW(), NOW(),
        '00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p WHERE r.code = 'ADMIN';
