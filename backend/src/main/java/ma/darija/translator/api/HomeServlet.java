package ma.darija.translator.api;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Serves the small built-in web demo page. The page is public; the REST API it calls is protected by HTTP Basic.
 */
public final class HomeServlet extends HttpServlet {

    private final byte[] page;

    public HomeServlet() {
        byte[] content;
        try (InputStream in = HomeServlet.class.getResourceAsStream("/static/index.html")) {
            content = in == null ? null : in.readAllBytes();
        } catch (IOException e) {
            content = null;
        }
        this.page = content;
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (page == null) {
            response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Demo page not found");
            return;
        }
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("text/html;charset=UTF-8");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.getOutputStream().write(page);
    }
}
