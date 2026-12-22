package com.eternivity.taskreminder.calendar;

import com.eternivity.taskreminder.exception.ResourceNotFoundException;
import com.eternivity.taskreminder.security.CurrentUser;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/feed")
public class FeedController {

    private final FeedService service;

    public FeedController(FeedService service) {
        this.service = service;
    }

    /** Makes a new feed link (the old one stops working). The link is only shown now. */
    @PostMapping
    public Map<String, String> create(@CurrentUser String userId) {
        return Map.of("url", service.create(userId));
    }

    @DeleteMapping
    public ResponseEntity<Void> delete(@CurrentUser String userId) {
        service.delete(userId);
        return ResponseEntity.noContent().build();
    }

    /** The feed itself, for calendar apps: no sign-in, the secret in the link is the key. */
    @GetMapping("/{file}")
    public ResponseEntity<String> calendar(@PathVariable String file) {
        if (!file.endsWith(".ics")) throw new ResourceNotFoundException("Feed not found");
        String body = service.calendar(file.substring(0, file.length() - 4));
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "calendar", java.nio.charset.StandardCharsets.UTF_8))
                .cacheControl(CacheControl.noStore())
                .body(body);
    }
}
