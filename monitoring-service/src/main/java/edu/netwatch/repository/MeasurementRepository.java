package edu.netwatch.repository;

import edu.netwatch.model.Measurement;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MeasurementRepository extends JpaRepository<Measurement, Long> {
    Optional<Measurement> findByDeviceIdAndId(String deviceId, long id);
    Optional<Measurement> findFirstByDeviceIdOrderByMeasuredAtDescIdDesc(String deviceId);
    List<Measurement> findByDeviceIdAndMeasuredAtBetweenOrderByMeasuredAtDescIdDesc(
            String deviceId, Instant from, Instant to, Limit limit);
}
