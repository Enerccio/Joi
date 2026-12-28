package com.github.enerccio.joi.ui.convert;

import com.github.enerccio.joi.domain.convert.ConverterService;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.NotFoundException;
import com.vaadin.flow.server.ServiceInitEvent;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinServiceInitListener;
import com.vaadin.flow.server.VaadinServlet;
import com.vaadin.flow.server.VaadinServletRequest;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.WebApplicationContextUtils;

/**
 * The converter page is shown on its own port and nothing else is: a navigation in the browser goes to the address of the application, not to
 * that of the view, so a filter of paths would not see it. Found by Vaadin through {@code META-INF/services}.
 */
public class ConverterPortGuard implements VaadinServiceInitListener {

    @Override
    public void serviceInit(ServiceInitEvent event) {
        event.getSource().addUIInitListener(init -> init.getUI().addBeforeEnterListener(this::check));
    }

    private void check(BeforeEnterEvent event) {
        boolean converter = ConverterView.class.equals(event.getNavigationTarget());
        if (allowed(converter, converterPort(), port(VaadinRequest.getCurrent()))) {
            return;
        }
        event.rerouteToError(NotFoundException.class);
    }

    /** Whether the port of the request shows the page: the converter's port shows only the converter, the others all but it. */
    static boolean allowed(boolean converterPage, int converterPort, int port) {
        return converterPage == (converterPort != 0 && port == converterPort);
    }

    /** The port the request came to, -1 when it is not known. */
    private static int port(VaadinRequest request) {
        return request instanceof VaadinServletRequest servlet ? servlet.getLocalPort() : -1;
    }

    private static int converterPort() {
        VaadinServlet servlet = VaadinServlet.getCurrent();
        WebApplicationContext context = servlet == null || servlet.getServletContext() == null ? null
                : WebApplicationContextUtils.getWebApplicationContext(servlet.getServletContext());
        return context == null ? 0 : context.getBean(ConverterService.class).getPort();
    }
}
