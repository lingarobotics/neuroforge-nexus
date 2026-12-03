
#!/bin/sh
set -eu

if [ -z "${KEYCLOAK_ADMIN_CLIENT_SECRET:-}" ]; then
    echo "KEYCLOAK_ADMIN_CLIENT_SECRET must be set to configure the backend service client." >&2
    exit 1
fi

if [ -z "${NOTICE_TIMER_CLIENT_SECRET:-}" ]; then
    echo "NOTICE_TIMER_CLIENT_SECRET must be set to configure the scheduler client." >&2
    exit 1
fi

KCADM=/opt/keycloak/bin/kcadm.sh

echo "Authenticating with Keycloak..."

"$KCADM" config credentials \
    --server http://keycloak:8080 \
    --realm master \
    --user "$KEYCLOAK_ADMIN" \
    --password "$KEYCLOAK_ADMIN_PASSWORD"

echo "Applying account security policy..."
"$KCADM" update "realms/$KEYCLOAK_REALM" \
    -s verifyEmail=false \
    -s 'passwordPolicy=length(12)'

ensure_required_action() {
    alias="$1"
    name="$2"
    priority="$3"

    required_actions=$("$KCADM" get "authentication/required-actions" \
        -r "$KEYCLOAK_REALM" --fields alias,providerId --format csv --noquotes)
    action_exists="no"
    current_provider_id=""
    while IFS=, read -r listed_alias listed_provider_id remaining_fields; do
        if [ "$listed_alias" = "$alias" ]; then
            action_exists="yes"
            current_provider_id="$listed_provider_id"
            break
        fi
    done <<EOF
$required_actions
EOF

    if [ "$action_exists" = "yes" ] && [ "$current_provider_id" != "$alias" ]; then
        echo "Replacing required action '$alias' with provider ID '$alias'."
        if ! "$KCADM" delete "authentication/required-actions/$alias" -r "$KEYCLOAK_REALM"; then
            echo "Failed to remove invalid required action '$alias'." >&2
            exit 1
        fi
    fi

    if [ "$action_exists" != "yes" ] || [ "$current_provider_id" != "$alias" ]; then
        echo "Registering required action '$alias'..."
        if ! "$KCADM" create "authentication/register-required-action" \
            -r "$KEYCLOAK_REALM" \
            -s "alias=$alias" \
            -s "name=$name" \
            -s "providerId=$alias"; then
            echo "Failed to register required action '$alias'." >&2
            exit 1
        fi
    fi

    if ! "$KCADM" update "authentication/required-actions/$alias" \
        -r "$KEYCLOAK_REALM" \
        -s "alias=$alias" \
        -s "name=$name" \
        -s "providerId=$alias" \
        -s enabled=true \
        -s defaultAction=false \
        -s "priority=$priority"; then
        echo "Failed to configure required action '$alias'." >&2
        exit 1
    fi

    if ! verified_provider_id=$("$KCADM" get "authentication/required-actions/$alias" \
        -r "$KEYCLOAK_REALM" --fields providerId --format csv --noquotes); then
        echo "Unable to verify required action '$alias' after configuration." >&2
        exit 1
    fi
    if [ "$verified_provider_id" != "$alias" ]; then
        echo "Required action '$alias' has unexpected provider ID '$verified_provider_id'." >&2
        exit 1
    fi
}

echo "Configuring explicit account setup actions..."
ensure_required_action VERIFY_EMAIL "Verify Email" 10
ensure_required_action UPDATE_PASSWORD "Update Password" 20

# --------------------------------------------------
# Backend service client
# --------------------------------------------------

client_id=$("$KCADM" get clients -r "$KEYCLOAK_REALM" \
    -q clientId=neuroforge-backend --fields id --format csv --noquotes)

if [ -z "$client_id" ]; then
    echo "The neuroforge-backend client was not imported into Keycloak." >&2
    exit 1
fi

echo "Configuring backend service client..."

"$KCADM" update "clients/$client_id" -r "$KEYCLOAK_REALM" \
    -s "secret=$KEYCLOAK_ADMIN_CLIENT_SECRET"

service_account=$("$KCADM" get "clients/$client_id/service-account-user" \
    -r "$KEYCLOAK_REALM" --fields username --format csv --noquotes)

if [ -z "$service_account" ]; then
    echo "Keycloak did not create the backend service-account user." >&2
    exit 1
fi

"$KCADM" add-roles -r "$KEYCLOAK_REALM" \
    --uusername "$service_account" \
    --cclientid realm-management \
    --rolename manage-users

"$KCADM" add-roles -r "$KEYCLOAK_REALM" \
    --uusername "$service_account" \
    --cclientid realm-management \
    --rolename view-users

management_client_id=$("$KCADM" get clients -r "$KEYCLOAK_REALM" \
    -q clientId=realm-management --fields id --format csv --noquotes)

if [ -z "$management_client_id" ]; then
    echo "Unable to resolve the Keycloak realm-management client." >&2
    exit 1
fi

manage_users_id=$("$KCADM" get \
    "clients/$management_client_id/roles/manage-users" \
    -r "$KEYCLOAK_REALM" --fields id --format csv --noquotes)

view_users_id=$("$KCADM" get \
    "clients/$management_client_id/roles/view-users" \
    -r "$KEYCLOAK_REALM" --fields id --format csv --noquotes)

if [ -z "$manage_users_id" ] || [ -z "$view_users_id" ]; then
    echo "Unable to resolve the required Keycloak user-management roles." >&2
    exit 1
fi

existing_scope_roles=$("$KCADM" get \
    "clients/$client_id/scope-mappings/clients/$management_client_id" \
    -r "$KEYCLOAK_REALM" --fields name --format csv --noquotes)
has_manage_users="no"
has_view_users="no"
while IFS= read -r existing_scope_role; do
    case "$existing_scope_role" in
        manage-users) has_manage_users="yes" ;;
        view-users) has_view_users="yes" ;;
    esac
done <<EOF
$existing_scope_roles
EOF

missing_role_mappings='['
mapping_separator=''

if [ "$has_manage_users" != "yes" ]; then
    missing_role_mappings="${missing_role_mappings}${mapping_separator}{\"id\":\"$manage_users_id\",\"name\":\"manage-users\",\"clientRole\":true,\"containerId\":\"$management_client_id\"}"
    mapping_separator=','
fi

if [ "$has_view_users" != "yes" ]; then
    missing_role_mappings="${missing_role_mappings}${mapping_separator}{\"id\":\"$view_users_id\",\"name\":\"view-users\",\"clientRole\":true,\"containerId\":\"$management_client_id\"}"
fi

if [ "$missing_role_mappings" != '[' ]; then
    missing_role_mappings="${missing_role_mappings}]"
    if ! "$KCADM" create \
        "clients/$client_id/scope-mappings/clients/$management_client_id" \
        -r "$KEYCLOAK_REALM" \
        -b "$missing_role_mappings"; then
        echo "Failed to configure backend client scope mappings." >&2
        exit 1
    fi
fi

# --------------------------------------------------
# Notice termination scheduler client
# --------------------------------------------------

scheduler_client_id=$("$KCADM" get clients -r "$KEYCLOAK_REALM" \
    -q clientId=neuroforge-notice-scheduler \
    --fields id --format csv --noquotes)

if [ -z "$scheduler_client_id" ]; then
    echo "Creating missing notice scheduler client..."

    if ! "$KCADM" create clients -r "$KEYCLOAK_REALM" \
        -s 'clientId=neuroforge-notice-scheduler' \
        -s 'name=Notice termination scheduler' \
        -s enabled=true \
        -s clientAuthenticatorType=client-secret \
        -s publicClient=false \
        -s protocol=openid-connect \
        -s standardFlowEnabled=false \
        -s implicitFlowEnabled=false \
        -s directAccessGrantsEnabled=false \
        -s serviceAccountsEnabled=true \
        -s authorizationServicesEnabled=false \
        -s fullScopeAllowed=false; then
        echo "Failed to create the notice scheduler client." >&2
        exit 1
    fi

    scheduler_client_id=$("$KCADM" get clients -r "$KEYCLOAK_REALM" \
        -q clientId=neuroforge-notice-scheduler \
        --fields id --format csv --noquotes)

    if [ -z "$scheduler_client_id" ]; then
        echo "Failed to create the notice scheduler client." >&2
        exit 1
    fi
fi

echo "Configuring notice scheduler client secret..."

"$KCADM" update "clients/$scheduler_client_id" \
    -r "$KEYCLOAK_REALM" \
    -s 'clientId=neuroforge-notice-scheduler' \
    -s 'name=Notice termination scheduler' \
    -s enabled=true \
    -s clientAuthenticatorType=client-secret \
    -s publicClient=false \
    -s protocol=openid-connect \
    -s standardFlowEnabled=false \
    -s implicitFlowEnabled=false \
    -s directAccessGrantsEnabled=false \
    -s serviceAccountsEnabled=true \
    -s authorizationServicesEnabled=false \
    -s fullScopeAllowed=false \
    -s "secret=$NOTICE_TIMER_CLIENT_SECRET"

resolve_scheduler_mapper() {
    scheduler_mappers=$("$KCADM" get \
        "clients/$scheduler_client_id/protocol-mappers/models" \
        -r "$KEYCLOAK_REALM" --fields id,name,protocolMapper --format csv --noquotes)
    scheduler_mapper_id=""
    scheduler_mapper_type=""
    while IFS=, read -r mapper_id mapper_name mapper_type; do
        if [ "$mapper_name" = "notice-scheduler-api-audience" ]; then
            scheduler_mapper_id="$mapper_id"
            scheduler_mapper_type="$mapper_type"
            break
        fi
    done <<EOF
$scheduler_mappers
EOF
}

resolve_scheduler_mapper
if [ -z "$scheduler_mapper_id" ]; then
    echo "Creating scheduler API audience mapper..."
    if ! "$KCADM" create \
        "clients/$scheduler_client_id/protocol-mappers/models" \
        -r "$KEYCLOAK_REALM" \
        -s name=notice-scheduler-api-audience \
        -s protocol=openid-connect \
        -s protocolMapper=oidc-audience-mapper \
        -s 'config."included.custom.audience"=neuroforge-api' \
        -s 'config."id.token.claim"=false' \
        -s 'config."access.token.claim"=true' \
        -s 'config."always.include.value"=true'; then
        echo "Failed to create the scheduler API audience mapper." >&2
        exit 1
    fi
    resolve_scheduler_mapper
    if [ -z "$scheduler_mapper_id" ]; then
        echo "Unable to resolve the scheduler API audience mapper." >&2
        exit 1
    fi
fi

echo "Configuring scheduler API audience mapper..."
if ! "$KCADM" update \
    "clients/$scheduler_client_id/protocol-mappers/models/$scheduler_mapper_id" \
    -r "$KEYCLOAK_REALM" \
    -s name=notice-scheduler-api-audience \
    -s protocol=openid-connect \
    -s protocolMapper=oidc-audience-mapper \
    -s 'config."included.custom.audience"=neuroforge-api' \
    -s 'config."id.token.claim"=false' \
    -s 'config."access.token.claim"=true' \
    -s 'config."always.include.value"=true'; then
    echo "Failed to configure the scheduler API audience mapper." >&2
    exit 1
fi

resolve_scheduler_mapper
if [ "$scheduler_mapper_type" != "oidc-audience-mapper" ]; then
    echo "Scheduler API audience mapper has an unexpected provider type." >&2
    exit 1
fi

echo "Keycloak realm and service clients are ready."
