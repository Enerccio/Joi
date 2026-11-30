package com.github.enerccio.joi.ui.dialogs.joi;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.QueuedEvent;
import com.github.enerccio.joi.domain.service.QueuedEventService;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.joi.ui.JoiCssStyles;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.dialogs.ConfirmDialog;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.markdown.Markdown;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * The Events tab: her upcoming events, the {@link QueuedEvent}s that wait to be told to her at the next connection of a
 * node, in the order she is told them (the oldest first). Each card is one event: its kind, its text and when it
 * happened. A card's delete button deletes the event, so she is never told it. The list is read again when the tab is
 * shown.
 */
@Configurable
public class JoiEventsPart implements JoiDialogPart {

    @Autowired
    private Localization loc;

    @Autowired
    private QueuedEventService queuedEventService;

    private final DateFormat format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
    private Div list;
    private Span empty;
    private Joi joi;
    private final List<QueuedEvent> shown = new ArrayList<>();

    @Override
    public J_L caption() {
        return J_L.LABEL_EVENTS_TAB;
    }

    @Override
    public Component create() {
        Span hint = new Span(loc.getValue(J_L.HELP_EVENTS_TAB));
        hint.addClassName(CssStyles.HINT_TEXT);
        empty = new Span(loc.getValue(J_L.MSG_NO_UPCOMING_EVENTS));
        empty.addClassName(CssStyles.HINT_TEXT);
        list = new Div();
        list.addClassNames(JoiCssStyles.CHAT_TRANSCRIPT_CONTENT);
        list.setWidthFull();
        VerticalLayout layout = new VerticalLayout(hint, empty, list);
        layout.setSizeFull();
        layout.setPadding(false);
        layout.addClassName(JoiCssStyles.EVENTS_PANEL);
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
        shown.clear();
        shown.addAll(queuedEventService.findUpcoming(joi));
        list.removeAll();
        for (QueuedEvent event : shown) {
            list.add(card(event));
        }
        empty.setVisible(shown.isEmpty());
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
        Button delete = new Button(Solid.TRASH.create(), e -> ConfirmDialog.show(loc.getValue(J_L.MSG_CONFIRM_DELETE_EVENT), () -> delete(event)));
        delete.setThemeName("error tertiary small");
        delete.setTooltipText(loc.getValue(L.LABEL_DELETE));
        delete.setAriaLabel(loc.getValue(L.LABEL_DELETE));
        Div footer = new Div(time, delete);
        footer.addClassName(JoiCssStyles.CHAT_FOOTER);
        card.add(kind, text, footer);
        return card;
    }

    private void delete(QueuedEvent event) {
        try {
            queuedEventService.deleteUpcoming(joi, event.getUuid());
            reload();
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    // for tests

    /** The events shown, in the order she is told them. */
    public List<QueuedEvent> getShown() {
        return List.copyOf(shown);
    }

    /** The cards of the events. */
    public Div getList() {
        return list;
    }

    /** Deletes the event as its card's button does once confirmed. */
    void deleteForTest(QueuedEvent event) {
        delete(event);
    }
}
