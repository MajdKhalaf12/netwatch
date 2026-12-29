package edu.netwatch.websocket;

import edu.netwatch.model.Activity.*;
import edu.netwatch.model.Device.Status;

public sealed interface Events {
    record AlertRaised(String type, String deviceId, Rule rule, Double value) implements Events {
        public AlertRaised(String id, Rule rule, Double value) { this("ALERT_RAISED", id, rule, value); }
    }
    record DeviceStatus(String type, String deviceId, Status from, Status to) implements Events {
        public DeviceStatus(String id, Status from, Status to) { this("DEVICE_STATUS", id, from, to); }
    }
    record CommandDone(String type, String deviceId, long commandId, State status) implements Events {
        public CommandDone(String id, long commandId, State status) { this("COMMAND_DONE", id, commandId, status); }
    }
}
