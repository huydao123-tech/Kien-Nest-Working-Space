package com.cowork.dataaccess.repository;

import com.cowork.dataaccess.entity.WifiCredential;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface WifiCredentialRepository extends JpaRepository<WifiCredential, Long> {

    Optional<WifiCredential> findByBookingId(Long bookingId);
}
