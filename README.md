# TarPets E-Commerce

TarPets is a React and Material UI shop with a Java 17 Spring Boot API and MySQL.
It includes product categories and details, registration and login, pet profiles,
a cart, order history, and an administrator view for stock and prices.

## Source and verification

- Frontend in `SourceCode/frontend`. Run `npm ci`, `npm test`, and `npm run build`.
  Vite writes a new distribution to `dist`.
- API in `SourceCode/backend`. Use JDK 17 and run `./mvnw verify`. The test
  suite defaults to a fresh H2 in-memory database and starts HTTP on a loopback port.
- Flyway in `SourceCode/backend/src/main/resources/db/migration`. The API validates
  the schema and refuses automatic baseline of a nonempty unversioned database.
  The original SQL console export is retained as a reference. For a fresh
  isolated database, explicitly import `SourceCode/backend/src/main/resources/data.sql`
  after startup applies the migrations. It contains the original 58 catalog
  products and their original image URLs. It does not contain account fixtures.
  Then apply `SourceCode/database/catalog/V001__approved_product_corrections.sql`
  in the isolated database. It applies five catalog corrections on the original
  rows and can be rerun. It preserves existing prices and stock. Preview media
  for those five entries uses stable paths resolved by the private local media
  manifest. Review image usage rights before public release.
- Package only Vite's `dist` output for the frontend. The historic tracked CRA
  `SourceCode/frontend/build` predates source recovery.

## Environment

Provide process environment variables from a private file or secret manager.
The repository's `.env.example` only lists names. The API requires a MySQL
connection and a Base64 secret generated from at least 32 random bytes.
Use the `local` Spring profile and a private loopback database for development.
The default `prod` profile does not seed the database or enable Checkout.
The sole development proxy in Vite points to the loopback API
at port 8080. A separately hosted frontend can set `VITE_API_URL` and the API
can allow its exact origin through `TARPETS_FRONTEND_ORIGIN`.

Checkout is disabled by default. The `demo` mode requires a non-production
profile and an isolated TarPets database. It is explicitly labeled and never
contacts Stripe. An abandoned demo checkout expires after 15 minutes and the
server releases the related stock exactly once. The API quotes the cart and
records checkout and order totals in TRY. Shipping is ₺29.90 below ₺500 and
free at ₺500 or above. Historical totals are preserved.
The `stripe-test` mode also requires isolated configuration
and fresh test credentials, including the matching webhook signing secret.
Configure a webhook using the Stripe API version supported by the server SDK.
Stripe events must have a valid signature, refer to the stored session, and
confirm the amount and currency before an order is created. Use the disabled
mode for any environment where this setup has not been independently verified.
