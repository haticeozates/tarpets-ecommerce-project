# TarPets frontend

Run `npm ci` with Node.js 24, then `npm run dev` for a local Vite session.
Run `npm test` for the component and checkout tests or `npm run build`
for the production frontend in `dist`.

The development proxy uses the backend on loopback port 8080. For a separate
frontend origin, supply `VITE_API_URL` at build time and configure API CORS
for that exact origin. Only a Stripe test publishable key belongs in a
frontend environment variable.
