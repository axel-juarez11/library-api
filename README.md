# Library API

API REST para gestionar libros, socios, préstamos y multas de una biblioteca, con control de disponibilidad, reglas de negocio, reportes y documentación interactiva.

## Tecnologías

- Java 21
- Spring Boot 4, Spring Web MVC, Spring Data JPA, Bean Validation
- PostgreSQL 16
- Docker y Docker Compose (base de datos)
- Swagger / OpenAPI (springdoc)
- JUnit 5, Mockito y AssertJ
- Maven (con wrapper)

## Cómo correrlo

Requisitos: JDK 21 y Docker con Docker Compose.

1. Clona el repositorio:

   ```bash
   git clone https://github.com/axel-juarez11/library-api.git
   cd library-api
   ```

2. Levanta la base de datos:

   ```bash
   docker compose up -d
   ```

3. Ejecuta la aplicación:

   ```bash
   ./mvnw spring-boot:run
   ```

4. La API queda en `http://localhost:8080`.

La base de datos se expone en el puerto **5433** de tu máquina. Para apagarla:

```bash
docker compose down        # conserva los datos
docker compose down -v     # borra también los datos
```

### Variables de entorno

Todas tienen un valor por defecto pensado para desarrollo local y se pueden sobrescribir.

| Variable | Descripción | Valor por defecto |
|---|---|---|
| `DB_URL` | URL JDBC de la base de datos | `jdbc:postgresql://localhost:5433/library` |
| `DB_USER` | Usuario de la base de datos | `library_user` |
| `DB_PASSWORD` | Contraseña de la base de datos | `library_pass` |

### Configuración de la biblioteca

Se define en `application.yml`, bajo la clave `library`:

| Propiedad | Descripción | Valor por defecto |
|---|---|---|
| `library.loan-days` | Días de plazo de un préstamo | `7` |
| `library.max-active-loans` | Máximo de préstamos activos por socio | `3` |
| `library.fine-per-day` | Multa por día de retraso | `5.00` |
| `library.timezone` | Zona horaria para calcular "hoy" | `America/Mexico_City` |

## Documentación interactiva (Swagger)

Con la aplicación corriendo:

- Swagger UI: http://localhost:8080/swagger-ui/index.html
- Especificación OpenAPI (JSON): http://localhost:8080/v3/api-docs

![Swagger UI](docs/swagger.png)

## Endpoints principales

| Recurso | Endpoints |
|---|---|
| Libros | `POST /api/books`, `GET /api/books` (filtros `author` y `category`), `GET /api/books/{id}`, `PUT /api/books/{id}`, `DELETE /api/books/{id}` |
| Socios | `POST /api/members`, `GET /api/members` (filtro `active`), `GET /api/members/{id}`, `PUT /api/members/{id}`, `PATCH /api/members/{id}/activate`, `PATCH /api/members/{id}/deactivate` |
| Préstamos | `POST /api/loans`, `PUT /api/loans/{id}/return`, `GET /api/loans` (filtro `status`: `ACTIVE`, `OVERDUE`, `RETURNED`), `GET /api/loans/{id}`, `GET /api/members/{id}/loans` |
| Multas | `GET /api/fines` (filtro `paid`), `GET /api/members/{id}/fines`, `PATCH /api/fines/{id}/pay` |
| Reportes | `GET /api/reports/most-borrowed` (parámetro `limit`), `GET /api/reports/overdue` |

### Paginación

Todos los listados (libros, socios, préstamos, multas, y el historial de préstamos y multas de un socio) están paginados. Aceptan los parámetros `page`, `size` (máximo 100) y `sort`, además de sus filtros:

```bash
curl "http://localhost:8080/api/books?page=0&size=5&sort=title,asc"
curl "http://localhost:8080/api/books?author=martin"
curl "http://localhost:8080/api/loans?status=OVERDUE"
```

La respuesta incluye `content`, `page`, `size`, `totalElements` y `totalPages`. Los reportes no se paginan: `most-borrowed` ya limita sus resultados con `limit`.

### Ejemplo: prestar un libro

```bash
curl -X POST http://localhost:8080/api/loans \
  -H "Content-Type: application/json" \
  -d '{"bookId": 1, "memberId": 1}'
```

```json
{
  "id": 1,
  "bookId": 1,
  "bookTitle": "Clean Code",
  "memberId": 1,
  "memberName": "Ana López",
  "loanDate": "2026-11-15",
  "dueDate": "2026-11-22",
  "returnedAt": null,
  "status": "ACTIVE",
  "daysOverDue": 0
}
```

## Reglas de negocio

- No se puede prestar un libro sin copias disponibles.
- Un socio puede tener como máximo 3 préstamos activos.
- Un socio inactivo no puede pedir libros, y no se puede desactivar a un socio con préstamos activos.
- Un socio no puede tener prestado el mismo libro dos veces a la vez.
- El plazo de préstamo es de 7 días.
- Un socio con préstamos vencidos o con multas pendientes no puede pedir más libros.
- Al devolver con retraso se genera una multa de $5 por día de retraso.
- El ISBN de los libros y el correo de los socios son únicos (el correo no distingue mayúsculas).
- No se puede eliminar un libro con historial de préstamos.
- No se pueden reducir las copias totales de un libro por debajo de las que están prestadas.

## Decisiones de diseño

- **Estado calculado:** el estado `OVERDUE` de un préstamo no se guarda; se calcula a partir de la fecha límite y la fecha actual, así nunca queda desactualizado.
- **Transacciones:** prestar un libro (crear el préstamo y descontar una copia) y devolverlo ocurren de forma atómica con `@Transactional`.
- **Concurrencia:** el libro se bloquea con un bloqueo pesimista (`SELECT ... FOR UPDATE`) al prestar o devolver, para que dos socios no se lleven la última copia al mismo tiempo.
- **Dinero con `BigDecimal`**, nunca con `double`.
- **DTOs** (records) para no exponer las entidades directamente.
- **Consultas sin N+1:** los listados cargan libro y socio con `@EntityGraph`.
- **`Clock` inyectable** con zona horaria configurable, para que "hoy" no dependa de la zona del servidor y para tener tests de fechas deterministas.
- **Reportes con Stream API:** los reportes agrupan y ordenan con `groupingBy` y `Comparator`. Con un volumen grande de datos, lo correcto sería hacerlo en la base de datos con `GROUP BY`; está planteado como mejora futura.

## Formato de errores

Todos los errores comparten la misma estructura y nunca exponen detalles internos:

```json
{
  "timestamp": "2026-11-15T18:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Hay datos inválidos en la petición",
  "path": "/api/books",
  "fieldErrors": {
    "title": "must not be blank"
  }
}
```

| Código | Cuándo |
|---|---|
| 400 | Datos inválidos, JSON mal formado, parámetro o campo de orden inválido |
| 404 | Recurso o ruta no encontrados |
| 405 / 415 | Método HTTP o `Content-Type` no soportados |
| 409 | Valor duplicado (ISBN o correo) o violación de una restricción de datos |
| 422 | Regla de negocio incumplida |
| 500 | Error interno (el detalle solo queda en el log del servidor) |

## Tests

```bash
./mvnw test
```

El proyecto incluye pruebas unitarias con Mockito de los servicios (reglas de negocio, errores, cálculo de multas y reportes) y pruebas del manejo global de errores con MockMvc. Los tests de fechas usan un `Clock` fijo.

> `./mvnw test` ejecuta también la prueba que levanta el contexto de Spring, así que necesita la base de datos corriendo (`docker compose up -d`).

## Estructura del proyecto

```
src/main/java/com/axel/libraryapi/
├── config/        # Clock, OpenAPI
├── controller/    # Endpoints REST
├── dto/           # Requests, responses, PageResponse y ApiError
├── entity/        # Book, Member, Loan, Fine
├── exception/     # Excepciones y manejo global de errores
├── repository/    # Spring Data JPA
└── service/       # Reglas de negocio y reportes
```
