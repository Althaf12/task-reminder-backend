package com.eternivity.taskreminder.google;

import com.eternivity.taskreminder.security.CurrentUser;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/google")
public class GoogleController {

    private final GoogleCalendarService service;
    private final ObjectProvider<GoogleSyncTrigger> trigger;

    @Value("${app.base-url:http://localhost:5179}")
    private String appUrl;

    public GoogleController(GoogleCalendarService service, ObjectProvider<GoogleSyncTrigger> trigger) {
        this.service = service;
        this.trigger = trigger;
    }

    /** The Google consent page to send the browser to. */
    @GetMapping("/connect")
    public Map<String, String> connect(@CurrentUser String userId) {
        return Map.of("url", service.connectUrl(userId));
    }

    /**
     * Where Google sends the browser back. Open to all (see SecurityConfig) so a missing sign-in still lands on
     * the profile page with a message; the user is checked against the signed state.
     */
    @GetMapping("/callback")
    public ResponseEntity<Void> callback(@CurrentUser Object principal,
                                         @RequestParam(required = false) String code,
                                         @RequestParam(required = false) String state,
                                         @RequestParam(required = false) String error) {
        String userId = principal instanceof String s && !"anonymousUser".equals(s) ? s : null;
        String outcome = service.callback(userId, code, state, error);
        if ("connected".equals(outcome)) trigger.ifAvailable(t -> t.soon(userId));
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, appUrl + "/profile?google=" + outcome).build();
    }

    /** Syncs now and answers with the state afterwards. */
    @PostMapping("/sync")
    public GoogleCalendarService.Status sync(@CurrentUser String userId) {
        service.sync(userId);
        return service.status(userId);
    }

    @DeleteMapping
    public ResponseEntity<Void> disconnect(@CurrentUser String userId) {
        service.disconnect(userId);
        return ResponseEntity.noContent().build();
    }
}
