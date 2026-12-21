package com.reference.websocket.application;

import com.reference.websocket.infrastructure.security.SecurityUsersProperties;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.stream.Collectors;

/** Knows which usernames exist, so DMs and notifications to unknown users fail with 404 instead of vanishing. */
@Component
public class UserDirectory {

    private final Set<String> usernames;

    public UserDirectory(SecurityUsersProperties props) {
        this.usernames = props.users() == null ? Set.of()
            : props.users().stream().map(SecurityUsersProperties.UserAccount::username).collect(Collectors.toUnmodifiableSet());
    }

    public boolean exists(String username) { return usernames.contains(username); }

    public Set<String> all() { return usernames; }
}
