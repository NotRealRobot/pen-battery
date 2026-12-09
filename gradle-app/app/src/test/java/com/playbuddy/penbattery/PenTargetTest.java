package com.playbuddy.penbattery;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Test;

public class PenTargetTest {
    @Test public void autoSelectionPrefersTheSupportedModelAcrossTheEntireList() {
        assertEquals(2, PenTarget.autoSelectIndex(List.of("Other Stylus", "Dell Mouse", "Dell PN7522W")));
        assertEquals(-1, PenTarget.autoSelectIndex(List.of("Dell PN7522W", "Dell PN7522W")));
        assertEquals(-1, PenTarget.autoSelectIndex(List.of("Headphones", "Keyboard")));
    }
}
