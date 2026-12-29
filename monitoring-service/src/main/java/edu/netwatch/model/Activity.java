package edu.netwatch.model;

import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "activities", indexes = @Index(columnList = "device_id"))
public class Activity {
    public enum Rule { CPU_HIGH, MEMORY_HIGH, OFFLINE }
    public enum CommandType { GET_STATUS, RESTART_SIMULATION }
    public enum State { PENDING, SENT, DONE, FAILED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "device_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    public Device device;
    @Column(nullable = false)
    public Instant createdAt;
    @Enumerated(EnumType.STRING)
    public Rule rule;
    public Double reading;
    public String acknowledgedBy;
    public Instant acknowledgedAt;
    @Version
    public long version;

    @Enumerated(EnumType.STRING)
    public CommandType commandType;
    @Enumerated(EnumType.STRING)
    public State commandStatus;

    protected Activity() {}

    private Activity(Device device) {
        this.device = device;
        createdAt = Instant.now();
    }

    public static Activity alert(Device device, Rule rule, Double reading) {
        var row = new Activity(device);
        row.rule = rule;
        row.reading = reading;
        return row;
    }

    public static Activity command(Device device, CommandType type) {
        var row = new Activity(device);
        row.commandType = type;
        row.commandStatus = State.PENDING;
        return row;
    }
}
