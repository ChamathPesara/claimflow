package com.logicveda.claimflow;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.*;
import org.springframework.stereotype.Service;

@Service
public class DbUserDetailsService implements UserDetailsService {
    private final JdbcTemplate jdbc;
    public DbUserDetailsService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public UserDetails loadUserByUsername(String name) {
        List<AppUser> found = jdbc.query("""
            select u.id,u.company_id,u.username,u.password_hash,r.code,u.insurer_id,u.active
            from app_user u join role r on r.company_id=u.company_id and r.id=u.role_id
            where u.username=?""", (rs, i) -> {
                long id = rs.getLong(1);
                long ins = rs.getLong(6);
                Long insurer = rs.wasNull() ? null : ins;
                List<Long> branches = jdbc.queryForList(
                    "select branch_id from user_branch where user_id=?", Long.class, id);
                return new AppUser(id, rs.getLong(2), rs.getString(3), rs.getString(4),
                    rs.getString(5), insurer, branches, rs.getBoolean(7));
            }, name);
        if (found.isEmpty()) throw new UsernameNotFoundException("unknown user");
        return found.get(0);
    }
}
