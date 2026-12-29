package edu.netwatch.repository;

import edu.netwatch.model.Activity;
import edu.netwatch.model.Activity.State;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;

public interface ActivityRepository extends JpaRepository<Activity, Long> {
    List<Activity> findByRuleIsNotNullAndAcknowledgedAtIsNullOrderByIdDesc();
    Optional<Activity> findByIdAndRuleIsNotNull(long id);
    long countByRuleIsNotNullAndAcknowledgedAtIsNull();
    long countByCommandStatus(State status);

    @Modifying
    @Query("update Activity a set a.commandStatus = :next where a.id = :id " +
           "and a.device.id = :deviceId and a.commandStatus = :expected")
    int transition(long id, String deviceId, State expected, State next);
}
