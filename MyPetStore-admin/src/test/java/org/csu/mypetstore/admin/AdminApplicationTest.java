package org.csu.mypetstore.admin;

import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:mysql://localhost:3306/MyPetStore")
class AdminApplicationTest {
    @Test
    void independentConfiguration(@Autowired Environment env, @Autowired SqlSessionFactory factory) {
        assertThat(env.getProperty("server.port")).isEqualTo("8081");
        assertThat(env.getProperty("server.servlet.session.cookie.name")).isEqualTo("PETSTORE_ADMIN_SESSION");
        assertThat(env.getProperty("spring.sql.init.mode")).isEqualTo("never");
        assertThat(factory.getConfiguration()).isInstanceOf(com.baomidou.mybatisplus.core.MybatisConfiguration.class);
    }

    @Test
    void rendersLoginPage(@Autowired WebApplicationContext context) throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        mvc.perform(get("/")).andExpect(status().is3xxRedirection());
        String html = mvc.perform(get("/login")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("管理员登录", "_csrf");
    }
}
