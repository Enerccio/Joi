package com.github.enerccio.joi.node.fx;

import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.ZoomEvent;
import org.junit.jupiter.api.Test;

import java.awt.event.InputEvent;
import java.awt.event.MouseWheelEvent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BrowserInputTest {

    private final BrowserInput input = new BrowserInput();

    @Test
    void aDragIsAPressMovesWithTheButtonDownAndARelease() {
        java.awt.event.MouseEvent pressed = input.mouse(mouse(MouseEvent.MOUSE_PRESSED, 10.4, 20.6, MouseButton.PRIMARY, true));
        assertEquals(java.awt.event.MouseEvent.MOUSE_PRESSED, pressed.getID());
        assertEquals(java.awt.event.MouseEvent.BUTTON1, pressed.getButton());
        assertEquals(10, pressed.getX());
        assertEquals(21, pressed.getY());
        assertEquals(1, pressed.getClickCount());
        assertEquals(InputEvent.BUTTON1_DOWN_MASK, pressed.getModifiersEx() & InputEvent.BUTTON1_DOWN_MASK);

        java.awt.event.MouseEvent dragged = input.mouse(mouse(MouseEvent.MOUSE_DRAGGED, 40, 20, MouseButton.PRIMARY, true));
        assertEquals(java.awt.event.MouseEvent.MOUSE_DRAGGED, dragged.getID());
        assertEquals(java.awt.event.MouseEvent.NOBUTTON, dragged.getButton());
        assertEquals(InputEvent.BUTTON1_DOWN_MASK, dragged.getModifiersEx());

        java.awt.event.MouseEvent released = input.mouse(mouse(MouseEvent.MOUSE_RELEASED, 40, 20, MouseButton.PRIMARY, false));
        assertEquals(java.awt.event.MouseEvent.MOUSE_RELEASED, released.getID());
        assertEquals(java.awt.event.MouseEvent.BUTTON1, released.getButton());
        assertEquals(0, released.getModifiersEx());
    }

    @Test
    void theRightButtonAndTheKeysHeldAreKept() {
        MouseEvent event = new MouseEvent(MouseEvent.MOUSE_PRESSED, 1, 1, 1, 1, MouseButton.SECONDARY, 1, true, false, false, true,
                false, false, true, false, false, false, null);
        java.awt.event.MouseEvent pressed = input.mouse(event);
        assertEquals(java.awt.event.MouseEvent.BUTTON3, pressed.getButton());
        assertEquals(InputEvent.BUTTON3_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK | InputEvent.META_DOWN_MASK, pressed.getModifiersEx());
    }

    @Test
    void aClickIsNotSentAgain() {
        assertNull(input.mouse(mouse(MouseEvent.MOUSE_CLICKED, 1, 1, MouseButton.PRIMARY, false)));
    }

    @Test
    void aScrollIsAWheelOfAsManyPixelsKeepingTheRest() {
        MouseWheelEvent up = input.scroll(scroll(40));
        assertEquals(java.awt.event.MouseEvent.MOUSE_WHEEL, up.getID());
        assertEquals(MouseWheelEvent.WHEEL_BLOCK_SCROLL, up.getScrollType());
        assertEquals(40, up.getWheelRotation());
        assertEquals(0, up.getModifiersEx());

        assertNull(input.scroll(scroll(-0.6)));
        // -0.6 and -0.6 make a pixel down, with 0.2 left
        assertEquals(-1, input.scroll(scroll(-0.6)).getWheelRotation());
        assertEquals(-1, input.scroll(scroll(-0.8)).getWheelRotation());
    }

    @Test
    void aPinchIsAWheelWithControlApartUpTogetherDown() {
        MouseWheelEvent apart = input.zoom(zoom(1.1));
        assertEquals((int) (Math.log(1.1) * BrowserInput.PINCH_PIXELS), apart.getWheelRotation());
        assertEquals(InputEvent.CTRL_DOWN_MASK, apart.getModifiersEx());

        BrowserInput fresh = new BrowserInput();
        assertEquals(-22, fresh.zoom(zoom(0.8)).getWheelRotation());
        assertNull(fresh.zoom(zoom(1)));
        assertNull(fresh.zoom(zoom(Double.NaN)));
    }

    private static MouseEvent mouse(javafx.event.EventType<MouseEvent> type, double x, double y, MouseButton button, boolean down) {
        return new MouseEvent(type, x, y, x, y, button, 1, false, false, false, false, down, false, false, false, false, false, null);
    }

    private static ScrollEvent scroll(double deltaY) {
        return new ScrollEvent(ScrollEvent.SCROLL, 5, 5, 5, 5, false, false, false, false, false, false, 0, deltaY, 0, deltaY,
                ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null);
    }

    private static ZoomEvent zoom(double factor) {
        return new ZoomEvent(ZoomEvent.ZOOM, 5, 5, 5, 5, false, false, false, false, false, false, factor, factor, null);
    }
}
