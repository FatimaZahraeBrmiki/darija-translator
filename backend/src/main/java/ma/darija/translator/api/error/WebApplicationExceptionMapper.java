package ma.darija.translator.api.error;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import ma.darija.translator.api.dto.ErrorResponse;

import java.util.Map;

@Provider
@Produces(MediaType.APPLICATION_JSON)
public class WebApplicationExceptionMapper implements ExceptionMapper<WebApplicationException> {

    @Context
    private UriInfo uriInfo;

    @Context
    private HttpServletRequest request;

    @Override
    public Response toResponse(WebApplicationException exception) {
        Response original = exception.getResponse();
        int status = original == null ? 500 : original.getStatus();
        String code = switch (status) {
            case 400 -> "BAD_REQUEST";
            case 401 -> "UNAUTHORIZED";
            case 403 -> "FORBIDDEN";
            case 404 -> "NOT_FOUND";
            case 405 -> "METHOD_NOT_ALLOWED";
            case 406 -> "NOT_ACCEPTABLE";
            case 415 -> "UNSUPPORTED_MEDIA_TYPE";
            default -> "HTTP_ERROR";
        };
        String message = switch (status) {
            case 400 -> "The request is malformed.";
            case 401 -> "Authentication is required.";
            case 403 -> "Access is denied.";
            case 404 -> "The requested resource was not found.";
            case 405 -> "This HTTP method is not allowed for the requested resource.";
            case 406 -> "The requested response media type is not supported.";
            case 415 -> "The request content type is not supported. Use application/json.";
            default -> "The request could not be completed.";
        };

        ErrorResponse error = ErrorSupport.error(status, ErrorSupport.reasonPhrase(status), code, message, uriInfo, request);
        Response.ResponseBuilder builder = Response.status(status)
                .type(MediaType.APPLICATION_JSON_TYPE.withCharset("UTF-8"))
                .entity(error);

        if (original != null) {
            for (Map.Entry<String, java.util.List<Object>> header : original.getHeaders().entrySet()) {
                if (!header.getKey().equalsIgnoreCase("Content-Type")
                        && !header.getKey().equalsIgnoreCase("Content-Length")) {
                    builder.header(header.getKey(), header.getValue().toArray());
                }
            }
        }
        return builder.build();
    }
}
