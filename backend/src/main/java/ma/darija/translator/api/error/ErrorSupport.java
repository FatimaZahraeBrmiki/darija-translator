package ma.darija.translator.api.error;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.UriInfo;
import ma.darija.translator.api.dto.ErrorResponse;

import java.time.Instant;

public final class ErrorSupport {

    public static final String REQUEST_ID_ATTRIBUTE = "darija.requestId";

    private ErrorSupport() {
    }

    public static ErrorResponse error(int status, String reason, String code, String message,
                                      UriInfo uriInfo, HttpServletRequest request) {
        String path = uriInfo == null ? null : uriInfo.getRequestUri().getPath();
        return new ErrorResponse(Instant.now().toString(), status, reason, code, message, path, requestId(request));
    }

    public static String requestId(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        Object value = request.getAttribute(REQUEST_ID_ATTRIBUTE);
        return value == null ? null : value.toString();
    }

    public static String reasonPhrase(int status) {
        jakarta.ws.rs.core.Response.Status known = jakarta.ws.rs.core.Response.Status.fromStatusCode(status);
        return known == null ? "HTTP " + status : known.getReasonPhrase();
    }
}
