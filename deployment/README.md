# Deploy Oduva Marga

## Requirements

Use a Linux host with Podman and the `podman-compose` provider. Install Bash and OpenSSL on the host. Point the classroom hostname to the host and obtain a TLS certificate for that name. Place the certificate chain in `fullchain.pem` and the private key in `privkey.pem` in a directory readable by the proxy container.

Run the commands below from the repository root. Set `PODMAN_COMPOSE_PROVIDER` to the installed provider's absolute path if it is outside the usual search path.

## Commission an installation

```sh
export PODMAN_COMPOSE_PROVIDER=podman-compose
deployment/configure classroom.example.edu /absolute/path/to/tls
deployment/bootstrap prepare
```

The configure command generates separate database and identity secrets in a restricted `.env` file. The bootstrap command builds and starts the stack, then adds the first named IT administrator. It prompts for that administrator's email, name, and temporary password. Share the temporary password with the named administrator through a secure channel.

The named administrator signs in at the classroom URL and follows the prompts to enroll an authenticator app and replace the temporary password. Open the classroom after sign-in to complete verification. Then retire the temporary Keycloak administrator.

```sh
deployment/bootstrap finish
```

The finish command verifies that a named administrator has reached the LMS, deletes the temporary Keycloak administrator, and removes its credentials from the deployment configuration. The named administrator creates professors, students, and other IT administrators from the **Accounts** page.

Use a private bind address or restrict the host firewall to your institution's network if the classroom should be reachable only there. The optional third and fourth arguments to `deployment/configure` set the external HTTPS port and the IPv4 bind address. Refer to [the example environment](../.env.example) for names. Protect the environment file and TLS private key as deployment credentials.

## Services and health

Caddy is the only host-facing service. It serves the React build, proxies the Spring Boot API and sign-in endpoints, and exposes the Keycloak realm endpoints used by browsers. Keycloak administration, both PostgreSQL instances, and the Spring Boot management port sit on the private container network. The application stores uploads with classroom records in PostgreSQL, so a classroom database backup includes the files.

```sh
podman compose ps
podman compose logs --tail 100 app keycloak
podman healthcheck run "$(podman compose ps -q app)"
podman healthcheck run "$(podman compose ps -q keycloak)"
```

Review logs on the deployment host and restrict who can read them. Replace TLS files before they expire and restart `proxy` to load the new certificate.

## Back up and restore

Keep the deployment environment and TLS material in an encrypted backup separate from source control. After the temporary administrator has been retired, use a maintenance window to pause writes and dump both databases.

```sh
umask 077
mkdir classroom-backup
podman compose stop proxy app keycloak
podman compose exec -T db pg_dump -U classroom -Fc classroom > classroom-backup/classroom.dump
podman compose exec -T identity-db pg_dump -U keycloak -Fc keycloak > classroom-backup/keycloak.dump
podman compose up -d
```

Check both commands succeeded and keep the database dumps together. To restore, use a fresh stack with empty volumes, the backed-up `.env`, and the same hostname and TLS configuration. Restore the database dumps before starting the application and Keycloak.

```sh
podman compose up -d db identity-db
podman compose exec -T db pg_isready -U classroom -d classroom
podman compose exec -T identity-db pg_isready -U keycloak -d keycloak
podman compose exec -T db pg_restore -U classroom -d classroom --single-transaction < classroom-backup/classroom.dump
podman compose exec -T identity-db pg_restore -U keycloak -d keycloak --single-transaction < classroom-backup/keycloak.dump
podman compose up -d --build --force-recreate
```

After restoration, sign in with a named administrator and check that an enrolled user can open a course and download a known file.

## Upgrade

Take a coordinated backup before changing the deployment. Read the release notes for the version being deployed, including any PostgreSQL or Keycloak upgrade instructions. Build and start from the new checkout with the existing environment and data volumes.

```sh
podman compose up -d --build --force-recreate
podman compose ps
```

Spring Boot applies versioned Flyway migrations at startup. Keycloak imports the realm on a fresh database. Existing realms keep their database configuration on restart. Apply any later realm changes according to the release instructions. To roll back an upgrade that changed storage, restore the previous application version and its matching pre-upgrade backup together.

## Recover administrator access

From the deployment host, stop Keycloak before running its recovery command. Set a new temporary recovery password in the terminal environment without echoing it.

```sh
read -rs RECOVERY_PASSWORD
export RECOVERY_PASSWORD
podman compose stop keycloak
podman compose -f compose.yml -f deployment/recovery.compose.yml run --rm --no-deps keycloak \
  bootstrap-admin user --optimized --username recovery-admin --password:env RECOVERY_PASSWORD
unset RECOVERY_PASSWORD
podman compose up -d
```

Use `kcadm.sh` inside the Keycloak container to restore access to the named LMS administrator. Authenticate to the `master` realm at `http://127.0.0.1:8080/auth` and manage the target account in the `oduvamarga` realm. Use a temporary CLI configuration file and delete it after recovery. Verify the named administrator can sign in to the LMS, then delete the temporary recovery administrator from `master`. [Keycloak recovery instructions](https://www.keycloak.org/server/bootstrap-admin-recovery)
