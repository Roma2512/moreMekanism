package ru.vanilaworld.moremekanism.events;

import net.neoforged.bus.api.Event;

public class MouseScrollEvent extends Event {
    private final double xOffset;
    private final double yOffset;

    public MouseScrollEvent(double xOffset, double yOffset) {
        this.xOffset = xOffset;
        this.yOffset = yOffset;
    }

    public double getXOffset() {
        return xOffset;
    }

    public double getYOffset() {
        return yOffset;
    }
}