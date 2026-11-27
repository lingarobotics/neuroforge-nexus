#!/bin/sh
set -eu

if [ -z "${KEYCLOAK_ADMIN_CLIENT_SECRET:-}" ]; then
    echo "KEYCLOAK_ADMIN_CLIENT_SECRET must be set to configure the backend service client." >&2
    exit 1
fi

KCADM=/opt/keycloak/bin/kcadm.sh
"$KCADM" config credentials \
    --server http://keycloak:8080 \
    --realm master \
    --user "$KEYCLOAK_ADMIN" \
    --password "$KEYCLOAK_ADMIN_PASSWORD"

client_id=$("$KCADM" get clients -r "$KEYCLOAK_REALM" \
    -q clientId=neuroforge-backend --fields id --format csv --noquotes)
if [ -z "$client_id" ]; then
    echo "The neuroforge-backend client was not imported into Keycloak." >&2
    exit 1
fi

"$KCADM" update "clients/$client_id" -r "$KEYCLOAK_REALM" -s "secret=$KEYCLOAK_ADMIN_CLIENT_SECRET"
service_account=$("$KCADM" get "clients/$client_id/service-account-user" -r "$KEYCLOAK_REALM" \
    --fields username --format csv --noquotes)
if [ -z "$service_account" ]; then
    echo "Keycloak did not create the backend service-account user." >&2
    exit 1
fi

"$KCADM" add-roles -r "$KEYCLOAK_REALM" --uusername "$service_account" \
    --cclientid realm-management --rolename manage-users
"$KCADM" add-roles -r "$KEYCLOAK_REALM" --uusername "$service_account" \
    --cclientid realm-management --rolename view-users

management_client_id=$("$KCADM" get clients -r "$KEYCLOAK_REALM" \
    -q clientId=realm-management --fields id --format csv --noquotes)
manage_users_id=$("$KCADM" get "clients/$management_client_id/roles/manage-users" -r "$KEYCLOAK_REALM" \
    --fields id --format csv --noquotes)
view_users_id=$("$KCADM" get "clients/$management_client_id/roles/view-users" -r "$KEYCLOAK_REALM" \
    --fields id --format csv --noquotes)
if [ -z "$management_client_id" ] || [ -z "$manage_users_id" ] || [ -z "$view_users_id" ]; then
    echo "Unable to resolve the required Keycloak user-management roles." >&2
    exit 1
fi

role_mappings=$(printf \
    '[{"id":"%s","name":"manage-users","clientRole":true,"containerId":"%s"},{"id":"%s","name":"view-users","clientRole":true,"containerId":"%s"}]' \
    "$manage_users_id" "$management_client_id" "$view_users_id" "$management_client_id")
"$KCADM" create "clients/$client_id/scope-mappings/clients/$management_client_id" \
    -r "$KEYCLOAK_REALM" -b "$role_mappings"
echo "Keycloak realm and backend service client are ready."
