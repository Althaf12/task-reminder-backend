package com.eternivity.taskreminder.controller;

import com.eternivity.taskreminder.dto.ListDto.InviteView;
import com.eternivity.taskreminder.dto.ListDto.JoinRequest;
import com.eternivity.taskreminder.dto.ListDto.ListRequest;
import com.eternivity.taskreminder.dto.ListDto.ListView;
import com.eternivity.taskreminder.security.CurrentUser;
import com.eternivity.taskreminder.service.ListService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Shared lists, their members and invite links. */
@RestController
@RequestMapping("/api/v1/lists")
public class ListController {

    private final ListService service;

    public ListController(ListService service) {
        this.service = service;
    }

    @GetMapping
    public List<ListView> lists(@CurrentUser String userId) {
        return service.lists(userId);
    }

    @PostMapping
    public ResponseEntity<ListView> create(@CurrentUser String userId, @Valid @RequestBody ListRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(userId, request.name()));
    }

    @PutMapping("/{id}")
    public ListView rename(@CurrentUser String userId, @PathVariable UUID id, @Valid @RequestBody ListRequest request) {
        return service.rename(userId, id, request.name());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@CurrentUser String userId, @PathVariable UUID id) {
        service.delete(userId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/invite")
    public InviteView invite(@CurrentUser String userId, @PathVariable UUID id) {
        return service.invite(userId, id);
    }

    @DeleteMapping("/{id}/invite")
    public ResponseEntity<Void> stopInvite(@CurrentUser String userId, @PathVariable UUID id) {
        service.stopInvite(userId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/join")
    public ListView join(@CurrentUser String userId, @Valid @RequestBody JoinRequest request) {
        return service.join(userId, request.token());
    }

    /** Removes a member (owner), or leaves the list (anyone, with their own id). */
    @DeleteMapping("/{id}/members/{memberId}")
    public ResponseEntity<Void> removeMember(@CurrentUser String userId, @PathVariable UUID id, @PathVariable String memberId) {
        service.removeMember(userId, id, memberId);
        return ResponseEntity.noContent().build();
    }
}
