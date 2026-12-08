# Oduva Marga

Oduva Marga, “the road to study,” is a private classroom for a single institution. It includes course and enrollment approvals, teaching materials, scheduling, assessments, grading, and course discussions.

[Deploy with Podman Compose](deployment/README.md) · [First-release specification](baseline/desired-state/00001-classroom-first-release.md)

The React app lives in `web/`. The Spring Boot API, scheduled grading, and PostgreSQL migrations live in `server/`. The Compose stack builds both together with the production Keycloak realm.
