package com.example.gate_sensor;

public class GateEvent {
    private final String state;
    private final long ts;

    GateEvent(String state,long ts){
        this.state = state;
        this.ts = ts;
    }

    public String getState() {
        return state;
    }

    public long getTs() {
        return ts;
    }
}
