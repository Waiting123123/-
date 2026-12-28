package org.csu.mypetstore.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;

import java.time.LocalDateTime;

abstract class CustomerSessionFixture {
    @Autowired private JdbcTemplate accounts;
    final MockHttpSession session = new MockHttpSession();

    void signInAs(long id) {
        session.setAttribute(CustomerSession.USER_ID, id);
        session.setAttribute(CustomerSession.VERSION, accounts.queryForObject(
                "SELECT updated_at FROM store_user WHERE id = ?", LocalDateTime.class, id));
    }
}
