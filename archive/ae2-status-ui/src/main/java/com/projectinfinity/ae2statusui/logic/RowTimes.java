package com.projectinfinity.ae2statusui.logic;

import java.util.List;

/** The server's change times for one row, already converted to this client's clock. */
public record RowTimes(long lastChangeMs, List<Long> changeTimesMs) {
}
