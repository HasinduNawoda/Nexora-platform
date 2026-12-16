package com.nexora.backend.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public class UserInteractionBatchRequest {

    @NotEmpty(message = "events must not be empty")
    @Size(max = 30, message = "Maximum 30 events per batch")
    @Valid
    private List<UserInteractionRequest> events;

    public List<UserInteractionRequest> getEvents() { return events; }
    public void setEvents(List<UserInteractionRequest> events) { this.events = events; }
}
