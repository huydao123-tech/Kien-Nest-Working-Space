package com.cowork.dataaccess.repository;

import com.cowork.dataaccess.entity.Invoice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface InvoiceRepository extends JpaRepository<Invoice, Long> {

    @Query("select i from Invoice i left join fetch i.lines where i.booking.id = :bookingId")
    Optional<Invoice> findByBooking(@Param("bookingId") Long bookingId);
}
