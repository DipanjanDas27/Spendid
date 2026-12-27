# Spendid frontend

Run `npm ci` and `npm run dev` from this directory. See the [workspace guide](../docs/phase-10-workspace.md) for sign-in and integration tests.

## Source layout

| Inside src | Responsibility |
| --- | --- |
| main.tsx and App.tsx | Startup, providers and sign-in gate |
| pages/<feature>/ | Screens and code used by one feature |
| routes/ | Workspace navigation, paths and lazy loading |
| components/ui/ | Reusable controls and visual elements |
| components/custom/ | Spendid-specific components shared by screens |
| services/ | Axios requests, authentication, RTK Query endpoints and request builders |
| store/ | Redux configuration and middleware |
| types/ | Data types shared across features |
| lib/ | Reusable formatting and date helpers |
| styles/ and assets/ | Shared CSS and static assets |
| tests/ | Application and integration tests |

Add each new screen under its feature folder and register it in routes. Keep service tests beside the service. Move helpers into shared folders when multiple features use them. Keep financial calculations on the server.

Run `npm run lint`, `npm run build` and `npm test` to check the frontend. The live workspace test only runs through the backend test launcher.
