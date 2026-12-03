@description('Globally unique name for the Function App.')
param functionAppName string

@description('Globally unique, 3-24 character lowercase storage account name.')
@minLength(3)
@maxLength(24)
param storageAccountName string

param location string = resourceGroup().location

@description('Base URL of the Keycloak server, without a trailing slash.')
param keycloakBaseUrl string

param keycloakRealm string

param keycloakClientId string = 'neuroforge-notice-scheduler'

@description('Name of an existing RBAC-enabled Key Vault containing the scheduler client secret.')
param keyVaultName string

@description('Name of the Key Vault secret containing the scheduler client secret.')
param keyVaultClientSecretName string = 'notice-timer-client-secret'

@description('Full URL to POST /api/v1/internal/notices/terminate-due.')
param noticeTerminationApiUrl string

param noticeTerminationCron string = '0 30 18 * * *'

var hostingPlanName = '${functionAppName}-plan'
var storageDataRoleIds = [
  'b7e6dc6d-f1e8-4753-8033-0f276bb0955b'
  '974c5e8b-45b9-4653-ba55-5f855dd0fb88'
  '0a9a7e1f-b9d0-4cc4-a60d-0319b160aaa3'
]

resource keyVault 'Microsoft.KeyVault/vaults@2023-07-01' existing = {
  name: keyVaultName
}

resource storageAccount 'Microsoft.Storage/storageAccounts@2023-05-01' = {
  name: storageAccountName
  location: location
  sku: {
    name: 'Standard_LRS'
  }
  kind: 'StorageV2'
  properties: {
    allowBlobPublicAccess: false
    allowSharedKeyAccess: false
    minimumTlsVersion: 'TLS1_2'
    supportsHttpsTrafficOnly: true
  }
}

resource functionIdentity 'Microsoft.ManagedIdentity/userAssignedIdentities@2023-01-31' = {
  name: '${functionAppName}-identity'
  location: location
}

resource storageDataRoleAssignments 'Microsoft.Authorization/roleAssignments@2022-04-01' = [for roleId in storageDataRoleIds: {
  name: guid(storageAccount.id, functionIdentity.id, roleId)
  scope: storageAccount
  properties: {
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', roleId)
    principalId: functionIdentity.properties.principalId
    principalType: 'ServicePrincipal'
  }
}]

resource keyVaultSecretsUserRoleAssignment 'Microsoft.Authorization/roleAssignments@2022-04-01' = {
  name: guid(keyVault.id, functionIdentity.id, 'KeyVaultSecretsUser')
  scope: keyVault
  properties: {
    roleDefinitionId: subscriptionResourceId(
      'Microsoft.Authorization/roleDefinitions',
      '4633458b-17de-408a-b874-0445c86b69e6')
    principalId: functionIdentity.properties.principalId
    principalType: 'ServicePrincipal'
  }
}

resource hostingPlan 'Microsoft.Web/serverfarms@2023-12-01' = {
  name: hostingPlanName
  location: location
  kind: 'linux'
  sku: {
    name: 'EP1'
    tier: 'ElasticPremium'
    size: 'EP1'
    family: 'EP'
    capacity: 1
  }
  properties: {
    reserved: true
  }
}

resource functionApp 'Microsoft.Web/sites@2023-12-01' = {
  name: functionAppName
  location: location
  kind: 'functionapp,linux'
  identity: {
    type: 'UserAssigned'
    userAssignedIdentities: {
      '${functionIdentity.id}': {}
    }
  }
  properties: {
    serverFarmId: hostingPlan.id
    httpsOnly: true
    keyVaultReferenceIdentity: functionIdentity.id
    siteConfig: {
      linuxFxVersion: 'JAVA|25'
      appSettings: [
        {
          name: 'FUNCTIONS_EXTENSION_VERSION'
          value: '~4'
        }
        {
          name: 'FUNCTIONS_WORKER_RUNTIME'
          value: 'java'
        }
        {
          name: 'WEBSITE_RUN_FROM_PACKAGE'
          value: '1'
        }
        {
          name: 'AzureWebJobsStorage__accountName'
          value: storageAccount.name
        }
        {
          name: 'AzureWebJobsStorage__credential'
          value: 'managedidentity'
        }
        {
          name: 'AzureWebJobsStorage__clientId'
          value: functionIdentity.properties.clientId
        }
        {
          name: 'KEYCLOAK_BASE_URL'
          value: keycloakBaseUrl
        }
        {
          name: 'KEYCLOAK_REALM'
          value: keycloakRealm
        }
        {
          name: 'KEYCLOAK_CLIENT_ID'
          value: keycloakClientId
        }
        {
          name: 'KEYCLOAK_CLIENT_SECRET'
          value: '@Microsoft.KeyVault(SecretUri=${keyVault.properties.vaultUri}secrets/${keyVaultClientSecretName})'
        }
        {
          name: 'NOTICE_TERMINATION_API_URL'
          value: noticeTerminationApiUrl
        }
        {
          name: 'NOTICE_TERMINATION_CRON'
          value: noticeTerminationCron
        }
      ]
    }
  }
  dependsOn: [
    storageDataRoleAssignments
    keyVaultSecretsUserRoleAssignment
  ]
}

output functionAppHostName string = functionApp.properties.defaultHostName
