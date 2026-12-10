package com.logicveda.claimflow;

import java.util.Collection;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

public record AppUser(long id, long companyId, String username, String passwordHash, String role,
                      Long insurerId, List<Long> branchIds, boolean active) implements UserDetails {
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role));
    }
    public String getPassword() { return passwordHash; }
    public String getUsername() { return username; }
    public boolean isEnabled() { return active; }
}
