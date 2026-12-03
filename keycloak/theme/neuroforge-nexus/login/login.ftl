<#import "template.ftl" as layout>

<@layout.registrationLayout displayMessage=true; section>

<#if section = "header">
    Sign in to NeuroForge Nexus

<#elseif section = "form">

    <div class="neuroforge-branding">
        <div class="neuroforge-logo">NF</div>
        <div class="neuroforge-title">NeuroForge Nexus</div>
        <div class="neuroforge-subtitle">
            Software Delivery Coordination Platform
        </div>
    </div>

    <form id="kc-form-login"
          action="${url.loginAction}"
          method="post">

        <div class="kc-form-group">
            <label for="username">${msg("username")}</label>
            <input id="username"
                   class="form-control"
                   name="username"
                   value="${(login.username!'')}"
                   type="text"
                   autofocus
                   autocomplete="username"/>
        </div>

        <div class="kc-form-group">
            <label for="password">${msg("password")}</label>
            <div class="password-input-wrapper">
                <input id="password"
                   class="form-control"
                   name="password"
                   type="password"
                   autocomplete="current-password"/>
                <button type="button" id="password-toggle"
                        aria-label="Show password"
                        aria-pressed="false">
                    Show password
                </button>
            </div>
        </div>

        <div class="kc-form-group kc-full-width">
            <button id="kc-login"
                    class="neuroforge-button"
                    name="login"
                    type="submit">
                ${msg("doLogIn")}
            </button>
        </div>

        <#if realm.resetPasswordAllowed>
            <a id="forgot-password"
               href="${url.loginResetCredentialsUrl}">
                ${msg("doForgotPassword")}
            </a>
        </#if>

    </form>

<#elseif section = "info">

    <div class="neuroforge-register">
        Don't have an account? Contact your administrator.
    </div>

<#elseif section = "socialProviders">

    <#if social?? && social.providers?has_content>
        <div id="kc-social-login">
            <#list social.providers as provider>
                <a href="${provider.loginUrl}">
                    ${provider.displayName}
                </a>
            </#list>
        </div>
    </#if>

</#if>

<script>
(function() {
    var toggle = document.getElementById('password-toggle');
    var passwordInput = document.getElementById('password');
    if (toggle && passwordInput) {
        toggle.addEventListener('click', function() {
            var type = passwordInput.getAttribute('type');
            if (type === 'password') {
                passwordInput.setAttribute('type', 'text');
                toggle.setAttribute('aria-pressed', 'true');
                toggle.setAttribute('aria-label', 'Hide password');
                toggle.textContent = 'Hide password';
            } else {
                passwordInput.setAttribute('type', 'password');
                toggle.setAttribute('aria-pressed', 'false');
                toggle.setAttribute('aria-label', 'Show password');
                toggle.textContent = 'Show password';
            }
        });
    }
})();
</script>
</@layout.registrationLayout>
