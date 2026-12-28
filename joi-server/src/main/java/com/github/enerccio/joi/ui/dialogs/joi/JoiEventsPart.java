package com.github.enerccio.joi.ui.dialogs.joi;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.QueuedEvent;
import com.github.enerccio.joi.domain.alerts.Alert;
import com.github.enerccio.joi.domain.service.AlertService;
import com.github.enerccio.joi.domain.service.QueuedEventService;
import com.github.enerccio.joi.loc.A_L;
import com.github.enerccio.joi.ui.AssistantCssStyles;
import com.github.enerccio.joi.ui.JoiCssStyles;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.dialogs.ConfirmDialog;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H4;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.markdown.Markdown;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.text.DateFormat;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;

/**
 * The Events tab: her alerts ({@link AlertService}: when, the next time, her note, the function; a card's delete button removes one), then
 * her upcoming events, the {@link QueuedEvent}s that wait to be told to her at the next connection of a
 * node, in the order she is told them (the oldest first). Each card is one event: its kind, its text and when it
 * happened. A card's delete button deletes the event, so she is never told it, and takes only its card away (the list
 * keeps its place where the user scrolled to). The lists are read again when the tab is shown.
 */
@Configurable
public class JoiEventsPart implements JoiDialogPart {

    @Autowired
    private Localization loc;

    @Autowired
    private QueuedEventService queuedEventService;

    @Autowired
    private AlertService alertService;

    @Autowired
    private com.github.enerccio.joi.domain.service.NodeService nodeService;

    private final DateFormat format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
    private Div list;
    private Span empty;
    private Joi joi;
    private final List<QueuedEvent> shown = new ArrayList<>();
    private final List<Alert> alertsShown = new ArrayList<>();
    private Div alerts;
    private Span noAlerts;
    private static final DateTimeFormatter NEXT = DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm", Locale.ENGLISH);

    @Override
    public A_L caption() {
        return A_L.LABEL_EVENTS_TAB;
    }

    @Override
    public Component create() {
        H4 alertsTitle = new H4(loc.getValue(A_L.LABEL_HER_ALERTS));
        Span alertsHint = new Span(loc.getValue(A_L.HELP_ALERTS));
        alertsHint.addClassName(CssStyles.HINT_TEXT);
        noAlerts = new Span(loc.getValue(A_L.MSG_NO_ALERTS));
        noAlerts.addClassName(CssStyles.HINT_TEXT);
        alerts = new Div();
        alerts.addClassNames(JoiCssStyles.CHAT_TRANSCRIPT_CONTENT);
        alerts.setWidthFull();
        H4 eventsTitle = new H4(loc.getValue(A_L.LABEL_WAITING_EVENTS));
        Span hint = new Span(loc.getValue(A_L.HELP_EVENTS_TAB));
        hint.addClassName(CssStyles.HINT_TEXT);
        Button greet = new Button(loc.getValue(A_L.LABEL_GREET_ME), Solid.HAND.create(), e -> greet());
        greet.setTooltipText(loc.getValue(A_L.HELP_GREET_ME));
        empty = new Span(loc.getValue(A_L.MSG_NO_UPCOMING_EVENTS));
        empty.addClassName(CssStyles.HINT_TEXT);
        list = new Div();
        list.addClassNames(JoiCssStyles.CHAT_TRANSCRIPT_CONTENT);
        list.setWidthFull();
        VerticalLayout layout = new VerticalLayout(alertsTitle, alertsHint, noAlerts, alerts, eventsTitle, hint, greet, empty, list);
        layout.setSizeFull();
        layout.setPadding(false);
        layout.addClassName(AssistantCssStyles.EVENTS_PANEL);
        return layout;
    }

    @Override
    public void load(Joi joi) throws Exception {
        this.joi = joi;
        reload();
    }

    @Override
    public void shown() throws Exception {
        reload();
    }

    private void reload() throws Exception {
        if (joi == null || joi.getId() == null) {
            return;
        }
        alertsShown.clear();
        alertsShown.addAll(alertService.alerts(joi));
        alerts.removeAll();
        for (Alert alert : alertsShown) {
            alerts.add(alertCard(alert));
        }
        noAlerts.setVisible(alertsShown.isEmpty());
        shown.clear();
        shown.addAll(queuedEventService.findUpcoming(joi));
        list.removeAll();
        for (QueuedEvent event : shown) {
            list.add(card(event));
        }
        empty.setVisible(shown.isEmpty());
    }

    /** She greets the user on a connected node, with the events that wait: they leave the list as she is told them. */
    void greet() {
        switch (nodeService.greet(joi)) {
            case BEGUN -> Notification.success(loc.getValue(A_L.MSG_GREET_BEGUN));
            case BUSY -> Notification.warning(loc.getValue(A_L.MSG_GREET_BUSY));
            case NO_NODE -> Notification.warning(loc.getValue(A_L.MSG_GREET_NO_NODE));
        }
    }

    private Component card(QueuedEvent event) {
        Div card = new Div();
        card.addClassName(JoiCssStyles.CHAT_MESSAGE);
        Span kind = new Span(event.getKind());
        kind.addClassName(JoiCssStyles.CHAT_EVENT_KIND);
        Markdown text = new Markdown(StringUtils.defaultString(event.getText()));
        text.addClassName(JoiCssStyles.CHAT_MARKDOWN);
        Span time = new Span(event.getOccurredAt() == null ? "" : format.format(event.getOccurredAt()));
        time.addClassName(JoiCssStyles.CHAT_META);
        Button delete = new Button(Solid.TRASH.create(), e -> ConfirmDialog.show(loc.getValue(A_L.MSG_CONFIRM_DELETE_EVENT), () -> delete(event, card)));
        delete.setThemeName("error tertiary small");
        delete.setTooltipText(loc.getValue(L.LABEL_DELETE));
        delete.setAriaLabel(loc.getValue(L.LABEL_DELETE));
        Div footer = new Div(time, delete);
        footer.addClassName(JoiCssStyles.CHAT_FOOTER);
        card.add(kind, text, footer);
        return card;
    }

    private Component alertCard(Alert alert) {
        Div card = new Div();
        card.addClassName(JoiCssStyles.CHAT_MESSAGE);
        ZonedDateTime next = alertService.next(alert);
        Span when = new Span((alert.once() ? loc.getValue(A_L.LABEL_ALERT_ONCE) : alert.shortCron()) + " · " + loc.getValue(A_L.LABEL_ALERT_NEXT)
                + " " + (next == null ? "—" : NEXT.format(next)));
        when.addClassName(JoiCssStyles.CHAT_EVENT_KIND);
        Span note = new Span(StringUtils.defaultString(alert.note()));
        Span call = new Span(StringUtils.defaultIfBlank(alert.call(), loc.getValue(A_L.LABEL_ALERT_REMINDER)));
        call.addClassName(JoiCssStyles.CHAT_META);
        Button delete = new Button(Solid.TRASH.create(), e -> ConfirmDialog.show(loc.getValue(A_L.MSG_CONFIRM_DELETE_ALERT), () -> deleteAlert(alert, card)));
        delete.setThemeName("error tertiary small");
        delete.setTooltipText(loc.getValue(L.LABEL_DELETE));
        delete.setAriaLabel(loc.getValue(L.LABEL_DELETE));
        Div footer = new Div(call, delete);
        footer.addClassName(JoiCssStyles.CHAT_FOOTER);
        card.add(when, new Div(note), footer);
        return card;
    }

    /** Removes the alert and its card only: the others stay, and so does where the list was scrolled to. */
    private void deleteAlert(Alert alert, Component card) {
        try {
            alertService.remove(joi, alert.id());
            alertsShown.remove(alert);
            alerts.remove(card);
            noAlerts.setVisible(alertsShown.isEmpty());
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    /** Deletes the event and takes its card away only: the others stay, and so does where the list was scrolled to. */
    private void delete(QueuedEvent event, Component card) {
        try {
            queuedEventService.deleteUpcoming(joi, event.getUuid());
            shown.remove(event);
            list.remove(card);
            empty.setVisible(shown.isEmpty());
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    // for tests

    /** The events shown, in the order she is told them. */
    public List<QueuedEvent> getShown() {
        return List.copyOf(shown);
    }

    /** Her alerts as shown. */
    public List<Alert> getAlertsShown() {
        return List.copyOf(alertsShown);
    }

    /** Deletes the alert as its card's button does once confirmed. */
    void deleteAlertForTest(Alert alert) {
        deleteAlert(alert, alerts.getChildren().skip(alertsShown.indexOf(alert)).findFirst().orElseThrow());
    }

    /** The cards of the events. */
    public Div getList() {
        return list;
    }

    /** Deletes the event as its card's button does once confirmed. */
    void deleteForTest(QueuedEvent event) {
        delete(event, list.getChildren().skip(shown.indexOf(event)).findFirst().orElseThrow());
    }
}
