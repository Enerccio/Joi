package com.github.enerccio.joi.ui.convert;

import com.github.enerccio.joi.domain.convert.ConverterService;
import com.github.enerccio.llm.commons.ui.main.HealthServlet;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.context.support.WebApplicationContextUtils;

import java.io.IOException;

/**
 * Keeps the rest of Joi off the port of the converter page, which has no login: there only the Vaadin servlet answers (and the health
 * check), not the API nor the login of clients. Which views the Vaadin servlet shows on a port says {@link ConverterPortGuard}.
 */
public class ConverterPortFilter implements Filter {

    /** The name of the Vaadin servlet. */
    private static final String VAADIN = "JoiServlet";

    private int port;

    @Override
    public void init(FilterConfig config) {
        port = WebApplicationContextUtils.getRequiredWebApplicationContext(config.getServletContext()).getBean(ConverterService.class).getPort();
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws IOException, ServletException {
        if (port == 0 || request.getLocalPort() != port) {
            chain.doFilter(request, response);
            return;
        }
        HttpServletRequest http = (HttpServletRequest) request;
        HttpServletResponse answer = (HttpServletResponse) response;
        if (HealthServlet.PATH.equals(http.getRequestURI())) {
            chain.doFilter(request, response);
        } else if (!VAADIN.equals(http.getHttpServletMapping().getServletName())) {
            answer.sendError(HttpServletResponse.SC_NOT_FOUND);
        } else if ("GET".equals(http.getMethod()) && "/".equals(http.getRequestURI()) && http.getQueryString() == null) {
            // relative: the page may be behind a proxy with another address
            answer.setStatus(HttpServletResponse.SC_FOUND);
            answer.setHeader("Location", ConverterView.PATH);
        } else {
            chain.doFilter(request, response);
        }
    }
}
