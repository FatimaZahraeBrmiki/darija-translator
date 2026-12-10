package ma.darija.translator.security;

import jakarta.security.auth.message.AuthException;
import jakarta.security.auth.message.AuthStatus;
import jakarta.security.auth.message.MessageInfo;
import jakarta.security.auth.message.MessagePolicy;
import jakarta.security.auth.message.callback.CallerPrincipalCallback;
import jakarta.security.auth.message.callback.GroupPrincipalCallback;
import jakarta.security.auth.message.module.ServerAuthModule;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import ma.darija.translator.http.CorsPolicy;

import javax.security.auth.Subject;
import javax.security.auth.callback.Callback;
import javax.security.auth.callback.CallbackHandler;
import javax.security.auth.callback.UnsupportedCallbackException;
import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Jakarta Authentication (JASPIC) ServerAuthModule implementing HTTP Basic authentication.
 *
 * <p>Tomcat invokes this module for constrained resources. On success it tells the container about the authenticated
 * principal with the standard {@link CallerPrincipalCallback} and {@link GroupPrincipalCallback} callbacks, so the
 * principal and roles are available through {@code HttpServletRequest} and the JAX-RS {@code SecurityContext}.</p>
 */
public final class BasicJaspicAuthModule implements ServerAuthModule {

    private static final Logger LOGGER = Logger.getLogger(BasicJaspicAuthModule.class.getName());
    private static final String MANDATORY_KEY = "jakarta.security.auth.message.MessagePolicy.isMandatory";
    private static final String REALM = "Darija Translator";

    private final CredentialStore credentials;
    private final CorsPolicy corsPolicy;
    private CallbackHandler callbackHandler;

    public BasicJaspicAuthModule(CredentialStore credentials, CorsPolicy corsPolicy) {
        this.credentials = credentials;
        this.corsPolicy = corsPolicy;
    }

    @Override
    public void initialize(MessagePolicy requestPolicy, MessagePolicy responsePolicy,
                           CallbackHandler handler, Map<String, Object> options) throws AuthException {
        this.callbackHandler = handler;
        if (handler == null) {
            throw new AuthException("A CallbackHandler is required by BasicJaspicAuthModule");
        }
        LOGGER.info("JASPIC HTTP Basic authentication module initialized");
    }

    @Override
    public AuthStatus validateRequest(MessageInfo messageInfo, Subject clientSubject, Subject serviceSubject)
            throws AuthException {
        if (!(messageInfo.getRequestMessage() instanceof HttpServletRequest request)
                || !(messageInfo.getResponseMessage() instanceof HttpServletResponse response)) {
            return AuthStatus.SEND_FAILURE;
        }

        // CORS preflight requests never carry credentials and must be answered by the CORS filter.
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return AuthStatus.SUCCESS;
        }

        boolean mandatory = isMandatory(messageInfo);
        String authorization = request.getHeader("Authorization");

        if (authorization == null || authorization.isBlank()) {
            if (!mandatory) {
                return AuthStatus.SUCCESS;
            }
            return challenge(request, response);
        }

        BasicAuthParser.Credentials parsed = BasicAuthParser.parse(authorization);
        if (parsed == null) {
            if (!mandatory) {
                return AuthStatus.SUCCESS;
            }
            LOGGER.info(() -> "Malformed Basic authorization header from " + request.getRemoteAddr());
            return challenge(request, response);
        }

        AuthUser user = credentials.authenticate(parsed.username(), parsed.password());
        if (user == null) {
            LOGGER.info(() -> "Failed Basic authentication for user '" + parsed.username()
                    + "' from " + request.getRemoteAddr());
            return challenge(request, response);
        }

        try {
            callbackHandler.handle(new Callback[]{
                    new CallerPrincipalCallback(clientSubject, user),
                    new GroupPrincipalCallback(clientSubject, user.roles().toArray(String[]::new))
            });
        } catch (IOException | UnsupportedCallbackException | RuntimeException e) {
            throw new AuthException("Unable to register the authenticated principal", e);
        }

        clientSubject.getPrincipals().add(user);
        messageInfo.getMap().put("jakarta.servlet.http.authType", "BASIC");
        // Keep the API stateless: credentials are supplied on every request, no server-side session is created.
        messageInfo.getMap().put("jakarta.servlet.http.registerSession", "false");
        return AuthStatus.SUCCESS;
    }

    private AuthStatus challenge(HttpServletRequest request, HttpServletResponse response) {
        try {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setHeader("WWW-Authenticate", "Basic realm=\"" + REALM + "\", charset=\"UTF-8\"");
            response.setHeader("Cache-Control", "no-store");
            response.setHeader("Pragma", "no-cache");
            response.setHeader("X-Content-Type-Options", "nosniff");
            corsPolicy.apply(response, request.getHeader("Origin"));
            response.setCharacterEncoding("UTF-8");
            response.setContentType("application/json;charset=UTF-8");
            String body = "{\"timestamp\":\"" + Instant.now()
                    + "\",\"status\":401,\"error\":\"Unauthorized\",\"code\":\"UNAUTHORIZED\","
                    + "\"message\":\"Valid HTTP Basic credentials are required.\"}";
            response.getWriter().write(body);
            response.flushBuffer();
        } catch (IOException e) {
            LOGGER.warning("Unable to write the 401 response: " + e.getMessage());
        }
        return AuthStatus.SEND_CONTINUE;
    }

    private static boolean isMandatory(MessageInfo messageInfo) {
        Object value = messageInfo.getMap().get(MANDATORY_KEY);
        return value != null && Boolean.parseBoolean(value.toString());
    }

    @Override
    public AuthStatus secureResponse(MessageInfo messageInfo, Subject serviceSubject) {
        return AuthStatus.SEND_SUCCESS;
    }

    @Override
    public void cleanSubject(MessageInfo messageInfo, Subject subject) {
        // Nothing to clean: this module does not cache credentials.
    }

    @Override
    public Class<?>[] getSupportedMessageTypes() {
        return new Class<?>[]{HttpServletRequest.class, HttpServletResponse.class};
    }
}
