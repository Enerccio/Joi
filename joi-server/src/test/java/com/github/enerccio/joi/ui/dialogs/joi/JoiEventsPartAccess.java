package com.github.enerccio.joi.ui.dialogs.joi;

import com.github.enerccio.joi.domain.alerts.Alert;

/** The package-private parts of {@link JoiEventsPart} for the tests of other packages. */
public final class JoiEventsPartAccess {

    private JoiEventsPartAccess() {
    }

    public static void deleteAlert(JoiEventsPart part, Alert alert) {
        part.deleteAlertForTest(alert);
    }
}
