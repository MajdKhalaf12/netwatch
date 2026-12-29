package edu.netwatch.repository;

import edu.netwatch.model.Device;
import edu.netwatch.model.Device.Status;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;

public interface DeviceRepository extends JpaRepository<Device, String> {
    @Query("select d.id from Device d where d.keyHash = :hash")
    Optional<String> identify(String hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Device> findByIdAndKeyHash(String id, String keyHash);

    List<Device> findByStatus(Status status);
    long countByStatus(Status status);

    @Query("select d.id from Device d where d.status = 'ONLINE' and d.lastSeen < :cutoff")
    List<String> silentSince(Instant cutoff);

    @Modifying
    @Query("update Device d set d.status = 'OFFLINE', d.version = d.version + 1 " +
           "where d.id = :id and d.status = 'ONLINE' and d.lastSeen < :cutoff")
    int markOffline(String id, Instant cutoff);

    @Modifying
    @Query("update Device d set d.activeCommandId = :command where d.id = :id and d.activeCommandId is null")
    int reserve(String id, long command);

    @Modifying
    @Query("update Device d set d.activeCommandId = null where d.id = :id and d.activeCommandId = :command")
    int release(String id, long command);
}
