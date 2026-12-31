# ITSM API

API REST de gestión de servicios de TI (Java 25, Spring Boot 4.2.1, PostgreSQL 18, Flyway).

La especificación completa vive en `docs/` (`00-base.md` a `04-hitos.md`).

## Requisitos y configuración inicial

- **JDK 25 LTS** (con `JAVA_HOME` configurado)
- **Maven**
- **Docker en ejecución** (para las pruebas de integración con Testcontainers y `postgres:18-alpine`)
- **PostgreSQL 18** (solo para ejecutar la aplicación fuera de pruebas)

## Verificar (compilar y probar)

```powershell
mvn verify
```

Las pruebas levantan automáticamente una instancia temporal de `postgres:18-alpine` mediante Testcontainers y ejecutan las migraciones Flyway reales.

## Ejecutar localmente

1. Asegúrate de tener una base de datos en PostgreSQL 18.
2. Define las variables de conexión y arranca la aplicación:

```powershell
$env:SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:5432/itsm"
$env:SPRING_DATASOURCE_USERNAME = "itsm"
$env:SPRING_DATASOURCE_PASSWORD = "tu-password"
mvn spring-boot:run
```

> A partir de **H1**, si la base de datos no tiene aún ningún administrador efectivo, también se pueden definir `ITSM_ADMIN_EMAIL` e `ITSM_ADMIN_PASSWORD` (12 a 72 bytes) para crear el primer administrador al arrancar.

3. Comprueba el estado en:

```text
GET http://localhost:8080/actuator/health
```

## Propiedades principales

| Propiedad | Defecto |
| --- | --- |
| `itsm.security.token-ttl` | `8h` |
| `itsm.security.login-lock-duration` | `15m` |
| `itsm.security.cleanup-cron` | `0 0 3 * * *` |
| `itsm.time-zone` | `America/Mexico_City` |

## Estructura de módulos

```text
com.enterprise.itsm/
  shared/       errores, envoltorios, configuración, seguridad declarativa, utilidades
  core/         identity, access, organization, audit
  assets/
  servicedesk/
  problems/
```

Dirección de dependencias validada con ArchUnit (`ArchitectureTest`):
`shared` ← `core` ← `assets` ← `servicedesk` ← `problems`.
