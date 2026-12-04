package com.yubi.bondengine.domain.daycount;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Pure day-count fraction calculation contract (Section 6.2).
 */
public interface DayCount {

    BigDecimal fraction(LocalDate start, LocalDate end, AccrualContext ctx);
}
