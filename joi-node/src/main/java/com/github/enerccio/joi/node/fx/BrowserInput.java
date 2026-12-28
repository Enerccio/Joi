package com.github.enerccio.joi.node.fx;

import javafx.event.EventType;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.ZoomEvent;

import java.awt.Canvas;
import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.MouseWheelEvent;

/**
 * The pane's mouse, scroll and pinch, as the AWT events Chromium off screen takes ({@link ChromiumPane}): JCEF reads
 * their id, place, buttons and modifiers. A press, a drag and a release stay a press, a drag and a release (the page's
 * orbit controls turn her with a drag); a scroll is a wheel of as many pixels (they zoom); a pinch is a wheel with
 * Control held, as Chrome sends a trackpad's pinch to a page. The parts of a pixel a trackpad scrolls are kept for the
 * next event.
 */
final class BrowserInput {

    /** The source of the events: JCEF never looks at it, AWT wants one. */
    private static final Component SOURCE = new Canvas();
    /** Pixels of wheel per step of a pinch's {@code ln(zoom)}, as Chrome counts a pinch. */
    static final double PINCH_PIXELS = 100;

    private double scrollRest;
    private double pinchRest;

    /** The AWT event of a mouse event of the pane, null for one Chromium doesn't take. */
    java.awt.event.MouseEvent mouse(MouseEvent event) {
        int id = id(event.getEventType());
        if (id == 0) {
            return null;
        }
        int button = id == java.awt.event.MouseEvent.MOUSE_PRESSED || id == java.awt.event.MouseEvent.MOUSE_RELEASED
                ? button(event.getButton()) : java.awt.event.MouseEvent.NOBUTTON;
        int modifiers = keys(event.isShiftDown(), event.isControlDown(), event.isAltDown(), event.isMetaDown())
                | buttons(event.isPrimaryButtonDown(), event.isMiddleButtonDown(), event.isSecondaryButtonDown());
        return new java.awt.event.MouseEvent(SOURCE, id, System.currentTimeMillis(), modifiers, x(event.getX()), y(event.getY()),
                x(event.getScreenX()), y(event.getScreenY()), Math.max(event.getClickCount(), id == java.awt.event.MouseEvent.MOUSE_MOVED ? 0 : 1),
                event.isPopupTrigger(), button);
    }

    /**
     * The wheel of a scroll of the pane, null while it moved less than a pixel. JavaFX counts up as positive, AWT's
     * wheel rotation up as negative; JCEF sends the rotation of a block scroll as it is, which Chromium counts up as
     * positive again, so the rotation here is JavaFX's delta.
     */
    MouseWheelEvent scroll(ScrollEvent event) {
        scrollRest += event.getDeltaY();
        int pixels = (int) scrollRest;
        if (pixels == 0) {
            return null;
        }
        scrollRest -= pixels;
        return wheel(event.getX(), event.getY(), event.getScreenX(), event.getScreenY(),
                keys(event.isShiftDown(), event.isControlDown(), event.isAltDown(), event.isMetaDown()), pixels);
    }

    /** The wheel with Control of a pinch of the pane: apart grows her (scrolls up), together shrinks her. */
    MouseWheelEvent zoom(ZoomEvent event) {
        double factor = event.getZoomFactor();
        if (!(factor > 0) || Double.isInfinite(factor)) {
            return null;
        }
        pinchRest += Math.log(factor) * PINCH_PIXELS;
        int pixels = (int) pinchRest;
        if (pixels == 0) {
            return null;
        }
        pinchRest -= pixels;
        return wheel(event.getX(), event.getY(), event.getScreenX(), event.getScreenY(),
                keys(event.isShiftDown(), true, event.isAltDown(), event.isMetaDown()), pixels);
    }

    private static MouseWheelEvent wheel(double x, double y, double screenX, double screenY, int modifiers, int rotation) {
        return new MouseWheelEvent(SOURCE, java.awt.event.MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), modifiers,
                x(x), y(y), x(screenX), y(screenY), 0, false, MouseWheelEvent.WHEEL_BLOCK_SCROLL, 1, rotation, rotation);
    }

    private static int id(EventType<? extends MouseEvent> type) {
        if (type == MouseEvent.MOUSE_PRESSED) {
            return java.awt.event.MouseEvent.MOUSE_PRESSED;
        } else if (type == MouseEvent.MOUSE_RELEASED) {
            return java.awt.event.MouseEvent.MOUSE_RELEASED;
        } else if (type == MouseEvent.MOUSE_DRAGGED) {
            return java.awt.event.MouseEvent.MOUSE_DRAGGED;
        } else if (type == MouseEvent.MOUSE_MOVED) {
            return java.awt.event.MouseEvent.MOUSE_MOVED;
        } else if (type == MouseEvent.MOUSE_ENTERED) {
            return java.awt.event.MouseEvent.MOUSE_ENTERED;
        } else if (type == MouseEvent.MOUSE_EXITED) {
            return java.awt.event.MouseEvent.MOUSE_EXITED;
        }
        // a click is the press and the release Chromium already had
        return 0;
    }

    private static int button(MouseButton button) {
        return switch (button) {
            case PRIMARY -> java.awt.event.MouseEvent.BUTTON1;
            case MIDDLE -> java.awt.event.MouseEvent.BUTTON2;
            case SECONDARY -> java.awt.event.MouseEvent.BUTTON3;
            case null, default -> java.awt.event.MouseEvent.NOBUTTON;
        };
    }

    private static int keys(boolean shift, boolean control, boolean alt, boolean meta) {
        return (shift ? InputEvent.SHIFT_DOWN_MASK : 0) | (control ? InputEvent.CTRL_DOWN_MASK : 0)
                | (alt ? InputEvent.ALT_DOWN_MASK : 0) | (meta ? InputEvent.META_DOWN_MASK : 0);
    }

    private static int buttons(boolean primary, boolean middle, boolean secondary) {
        return (primary ? InputEvent.BUTTON1_DOWN_MASK : 0) | (middle ? InputEvent.BUTTON2_DOWN_MASK : 0)
                | (secondary ? InputEvent.BUTTON3_DOWN_MASK : 0);
    }

    private static int x(double x) {
        return (int) Math.round(x);
    }

    private static int y(double y) {
        return (int) Math.round(y);
    }
}
