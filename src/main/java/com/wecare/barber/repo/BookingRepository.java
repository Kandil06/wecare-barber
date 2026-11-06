package com.wecare.barber.repo;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.BookingStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    /** Bookings in the given statuses that overlap [from, to). */
    @Query("""
            select b from Booking b
            where b.shop.id = :shopId
              and b.status in :statuses
              and b.startTime < :to
              and b.endTime > :from
            """)
    List<Booking> findOverlapping(@Param("shopId") Long shopId,
                                  @Param("from") LocalDateTime from,
                                  @Param("to") LocalDateTime to,
                                  @Param("statuses") Collection<BookingStatus> statuses);

    List<Booking> findByCustomerIdOrderByStartTimeDesc(Long customerId);

    /** Locks the booking so a double tap on "Pay" can't charge twice. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") Long id);

    Optional<Booking> findByPaymentCheckoutRef(String paymentCheckoutRef);

    List<Booking> findByShopIdAndStartTimeBetweenOrderByStartTime(Long shopId, LocalDateTime from, LocalDateTime to);

    /** Account deletion: the customer's bookings, locked so a shop can't change one at the same moment. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.customer.id = :customerId")
    List<Booking> findByCustomerIdForUpdate(@Param("customerId") Long customerId);

    /** Account deletion: a shop's open bookings, locked so a customer can't change one at the same moment. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.shop.id = :shopId and b.status in :statuses")
    List<Booking> findByShopIdAndStatusInForUpdate(@Param("shopId") Long shopId,
                                                   @Param("statuses") Collection<BookingStatus> statuses);

    /** Admin shops list: [shopId, number of bookings] for the given shops. */
    @Query("select b.shop.id, count(b) from Booking b where b.shop.id in :shopIds group by b.shop.id")
    List<Object[]> countByShop(@Param("shopIds") Collection<Long> shopIds);
}
