package com.fooddelivery.ledger;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LedgerReportDateRangeTest {

private final LedgerReportController controller = new LedgerReportController(null);

@Test
void validateDateRange_throwsBadRequestWhenFromIsAfterTo() throws Exception {
    Method m = LedgerReportController.class.getDeclaredMethod("validateDateRange", LocalDate.class, LocalDate.class);
    m.setAccessible(true);

    InvocationTargetException ex = assertThrows(
            InvocationTargetException.class,
            () -> m.invoke(controller, LocalDate.of(2026, 12, 31), LocalDate.of(2026, 12, 1))
    );

    assertInstanceOf(ResponseStatusException.class, ex.getCause());
    ResponseStatusException rse = (ResponseStatusException) ex.getCause();
    assertEquals(HttpStatus.BAD_REQUEST, rse.getStatusCode());
}

@Test
void validateDateRange_allowsValidOrNullBounds() throws Exception {
    Method m = LedgerReportController.class.getDeclaredMethod("validateDateRange", LocalDate.class, LocalDate.class);
    m.setAccessible(true);

    assertDoesNotThrow(() -> m.invoke(controller, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
    assertDoesNotThrow(() -> m.invoke(controller, null, LocalDate.of(2026, 12, 31)));
    assertDoesNotThrow(() -> m.invoke(controller, LocalDate.of(2026, 12, 1), null));
    assertDoesNotThrow(() -> m.invoke(controller, null, null));
}

@Test
void buildDateFilter_usesIstanbulDayBoundaries() throws Exception {
    Method m = LedgerReportController.class.getDeclaredMethod("buildDateFilter", LocalDate.class, LocalDate.class, List.class);
    m.setAccessible(true);

    List<Object> params = new ArrayList<>();
    LocalDate from = LocalDate.of(2026, 12, 1);
    LocalDate to = LocalDate.of(2026, 12, 31);

    String sql = (String) m.invoke(controller, from, to, params);

    ZoneId zone = ZoneId.of("Europe/Istanbul");
    assertEquals(" AND created_at >= ? AND created_at < ?", sql);
    assertEquals(2, params.size());
    assertEquals(from.atStartOfDay(zone).toInstant(), (Instant) params.get(0));
    assertEquals(to.plusDays(1).atStartOfDay(zone).toInstant(), (Instant) params.get(1));
}

    @Test
    void upsertPolicy_rejectsNonPositiveRateOrBlankFields() throws Exception {
        Method m = LedgerReportController.class.getDeclaredMethod(
                "upsertPolicy", java.util.UUID.class, String.class, String.class, java.math.BigDecimal.class);
        m.setAccessible(true);
        java.util.UUID companyId = java.util.UUID.fromString("e8d76afd-742b-4bc1-9fe5-379bb5d9897d");
        for (java.math.BigDecimal bad : java.util.List.of(java.math.BigDecimal.ZERO, new java.math.BigDecimal("-5"))) {
            InvocationTargetException ex = assertThrows(
                    InvocationTargetException.class,
                    () -> m.invoke(controller, companyId, "COURIER", "PER_PACKAGE", bad)
            );
            assertInstanceOf(ResponseStatusException.class, ex.getCause());
            assertEquals(HttpStatus.BAD_REQUEST, ((ResponseStatusException) ex.getCause()).getStatusCode());
        }
        InvocationTargetException blankEx = assertThrows(
                InvocationTargetException.class,
                () -> m.invoke(controller, companyId, " ", "PER_PACKAGE", java.math.BigDecimal.TEN)
        );
        assertInstanceOf(ResponseStatusException.class, blankEx.getCause());
        assertEquals(HttpStatus.BAD_REQUEST, ((ResponseStatusException) blankEx.getCause()).getStatusCode());
    }
}
