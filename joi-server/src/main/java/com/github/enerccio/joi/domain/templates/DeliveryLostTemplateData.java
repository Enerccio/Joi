package com.github.enerccio.joi.domain.templates;

import com.github.enerccio.joi.loc.J_L;

/**
 * The data of {@code JoiPromptField.DELIVERY_LOST_NOTE}: the note before the message after a reply of hers that a device lost its
 * connection while receiving ({@code ChatMessage.deliveryLost}).
 */
public class DeliveryLostTemplateData extends JoiTemplateData {

    /** The device (node) that lost its connection. {@code {{node}}}. */
    @JoiTemplateDescription(loc = J_L.DESC_TEMPLATE_LOST_NODE)
    private String node;

    public String getNode() {
        return node;
    }

    public void setNode(String node) {
        this.node = node;
    }
}
