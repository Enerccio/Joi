package com.github.enerccio.joi.ui.tabs;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.tabs.Tab;
import com.vaadin.flow.component.tabs.TabSheet;

import java.util.Map;
import java.util.TreeMap;

/** Collects the tabs of a {@link TabSheet} by their numbers, then adds them to it in that order. */
public class OrderedTabs {

    private record Entry(Tab tab, Component content) {
    }

    private final Map<Integer, Entry> entries = new TreeMap<>();

    public Tab put(int order, String caption, Component content) {
        Tab tab = new Tab(caption);
        entries.put(order, new Entry(tab, content));
        return tab;
    }

    public Tab put(CoreTab place, String caption, Component content) {
        return put(place.order(), caption, content);
    }

    public void addTo(TabSheet sheet) {
        entries.values().forEach(entry -> sheet.add(entry.tab(), entry.content()));
    }
}
