package com.wecare.barber.service;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.BookingStatus;
import com.wecare.barber.domain.Shop;
import com.wecare.barber.domain.WorkingHours;
import com.wecare.barber.dto.Dtos.Slot;
import com.wecare.barber.repo.BookingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Computes free slots: a start time is free when, for the whole requested duration,
 * fewer bookings overlap it than the shop has chairs.
 */
@Service
public class AvailabilityService {

    static final List<BookingStatus> BLOCKING =
            Arrays.stream(BookingStatus.values()).filter(BookingStatus::blocksSlot).toList();

    private final BookingRepository bookings;
    private final Clock clock;

    public AvailabilityService(BookingRepository bookings, Clock clock) {
        this.bookings = bookings;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Slot> freeSlots(Shop shop, LocalDate date, int durationMinutes) {
        return freeSlots(shop, date, durationMinutes, null);
    }

    /** Same as {@link #freeSlots(Shop, LocalDate, int)}, but the booking {@code ignoreBookingId} doesn't count as taken. */
    @Transactional(readOnly = true)
    public List<Slot> freeSlots(Shop shop, LocalDate date, int durationMinutes, Long ignoreBookingId) {
        if (durationMinutes <= 0) {
            return List.of();
        }
        WorkingHours wh = shop.getWorkingHours().stream()
                .filter(w -> w.getDayOfWeek() == date.getDayOfWeek())
                .findFirst().orElse(null);
        if (wh == null || wh.isClosed() || wh.getOpenTime() == null || wh.getCloseTime() == null) {
            return List.of();
        }

        LocalDateTime dayOpen = date.atTime(wh.getOpenTime());
        LocalDateTime dayClose = date.atTime(wh.getCloseTime());
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneId.of(shop.getTimeZone())));
        List<Booking> taken = bookings.findOverlapping(shop.getId(), dayOpen, dayClose, BLOCKING).stream()
                .filter(b -> ignoreBookingId == null || !ignoreBookingId.equals(b.getId()))
                .toList();

        int step = Math.max(5, shop.getSlotIntervalMinutes());
        List<Slot> result = new ArrayList<>();
        for (LocalDateTime start = dayOpen;
             !start.plusMinutes(durationMinutes).isAfter(dayClose);
             start = start.plusMinutes(step)) {
            if (!start.isAfter(now)) {
                continue;
            }
            LocalDateTime end = start.plusMinutes(durationMinutes);
            int busy = maxConcurrent(taken, start, end);
            if (busy < shop.getChairs()) {
                result.add(new Slot(start, end, shop.getChairs() - busy));
            }
        }
        return result;
    }

    public boolean isFree(Shop shop, LocalDateTime start, int durationMinutes) {
        return freeSlots(shop, start.toLocalDate(), durationMinutes).stream()
                .anyMatch(s -> s.start().equals(start));
    }

    /** Is {@code start} free if the booking {@code ignoreBookingId} were moved out of the way (reschedule). */
    public boolean isFreeIgnoring(Shop shop, LocalDateTime start, int durationMinutes, Long ignoreBookingId) {
        return freeSlots(shop, start.toLocalDate(), durationMinutes, ignoreBookingId).stream()
                .anyMatch(s -> s.start().equals(start));
    }

    /**
     * Peak number of bookings running at the same moment inside [from, to).
     * Two bookings that both overlap the window but not each other only use one chair.
     */
    static int maxConcurrent(List<Booking> all, LocalDateTime from, LocalDateTime to) {
        List<Booking> overlapping = all.stream()
                .filter(b -> b.getStartTime().isBefore(to) && b.getEndTime().isAfter(from))
                .toList();
        int peak = 0;
        for (Booking b : overlapping) {
            LocalDateTime t = b.getStartTime().isBefore(from) ? from : b.getStartTime();
            int count = (int) overlapping.stream()
                    .filter(o -> !o.getStartTime().isAfter(t) && o.getEndTime().isAfter(t))
                    .count();
            peak = Math.max(peak, count);
        }
        return peak;
    }
}
