package com.tech.orbi.Repository;

import com.tech.orbi.entity.Route;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface RouteRepository extends JpaRepository<Route, Long> {

    List<Route> findByDriver_UserId(UUID driverUserId);

    @Query("SELECT r FROM Route r WHERE r.driver.userId = :driverId")
    List<Route> findByDriverId(@Param("driverId") UUID driverId);
}

