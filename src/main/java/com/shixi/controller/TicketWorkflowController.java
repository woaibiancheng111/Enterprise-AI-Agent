package com.shixi.controller;

import com.shixi.business.service.TicketWorkflow;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("tickets")
public class TicketWorkflowController {
    private final TicketWorkflow workflow;

    public TicketWorkflowController(TicketWorkflow workflow) {
        this.workflow = workflow;
    }

    @GetMapping
    public List<TicketWorkflow.View> list(@RequestParam(defaultValue = "0") int page) {
        return workflow.list(page);
    }

    @PostMapping("/{id}/events")
    public TicketWorkflow.View act(@PathVariable String id, @RequestBody TicketWorkflow.Request request) {
        return workflow.act(id, request);
    }
}
