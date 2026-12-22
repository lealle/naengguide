package com.example.project.domain.recipe.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import com.example.project.domain.recipe.service.RecipeService;
import com.example.project.member.domain.Users;
import com.example.project.security.config.JwtAuthenticationFilter;
import com.example.project.security.config.JwtService;
import com.example.project.security.config.SecurityConfiguration;
import com.example.project.security.token.TokenRepository;
import com.example.project.security.user.Role;

/**
 * 레시피 삭제·이미지 교체는 관리자만. 레시피 조회(GET)는 계속 공개.
 * 실제 SecurityConfiguration + 실제 RecipeController, RecipeService 만 mock.
 * 로그인 사용자는 실제 앱처럼 Users 객체(권한 문자열 = Role 이름)로 만든다.
 */
@SpringJUnitWebConfig(classes = {SecurityConfiguration.class, RecipeSecurityTest.TestConfig.class})
class RecipeSecurityTest {

    @Configuration
    @EnableWebMvc
    static class TestConfig {
        @Bean
        JwtAuthenticationFilter jwtAuthenticationFilter() {
            return new JwtAuthenticationFilter(mock(JwtService.class), mock(UserDetailsService.class),
                    mock(TokenRepository.class));
        }

        @Bean
        AuthenticationProvider authenticationProvider() {
            return mock(AuthenticationProvider.class);
        }

        @Bean
        LogoutHandler logoutHandler() {
            return mock(LogoutHandler.class);
        }

        @Bean
        RecipeService recipeService() {
            return mock(RecipeService.class);
        }

        @Bean
        RecipeController recipeController(RecipeService recipeService) {
            return new RecipeController(recipeService);
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired RecipeService recipeService;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        reset(recipeService);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static RequestPostProcessor loginAs(Role role) {
        Users user = Users.builder().userId(1L).email(role.name().toLowerCase() + "@test").role(role).build();
        return authentication(new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
    }

    private static MockMultipartFile image() {
        return new MockMultipartFile("file", "a.jpg", "image/jpeg", new byte[] {1});
    }

    @Test
    void 비로그인_삭제는_거부되고_서비스를_호출하지_않는다() throws Exception {
        // W5: 비로그인은 401 (권한 부족 403 은 로그인 사용자 케이스)
        mvc.perform(delete("/api/recipes/1")).andExpect(status().isUnauthorized());
        verify(recipeService, never()).deleteRecipe(anyLong());
    }

    @Test
    void 비로그인_이미지_교체는_거부되고_서비스를_호출하지_않는다() throws Exception {
        mvc.perform(multipart("/api/recipes/1/image").file(image())).andExpect(status().isUnauthorized());
        verify(recipeService, never()).uploadRecipeImage(anyLong(), any());
    }

    @Test
    void 일반_사용자는_삭제_이미지_교체_403() throws Exception {
        mvc.perform(delete("/api/recipes/1").with(loginAs(Role.USER))).andExpect(status().isForbidden());
        mvc.perform(multipart("/api/recipes/1/image").file(image()).with(loginAs(Role.USER)))
                .andExpect(status().isForbidden());
        verify(recipeService, never()).deleteRecipe(anyLong());
        verify(recipeService, never()).uploadRecipeImage(anyLong(), any());
    }

    @Test
    void 관리자는_삭제_이미지_교체_200() throws Exception {
        mvc.perform(delete("/api/recipes/1").with(loginAs(Role.ADMIN))).andExpect(status().isOk());
        mvc.perform(multipart("/api/recipes/1/image").file(image()).with(loginAs(Role.ADMIN)))
                .andExpect(status().isOk());
        verify(recipeService).deleteRecipe(1L);
        verify(recipeService).uploadRecipeImage(org.mockito.ArgumentMatchers.eq(1L), any());
    }

    @Test
    void 레시피_조회는_비로그인도_계속_공개() throws Exception {
        mvc.perform(get("/api/recipes/1")).andExpect(status().isOk());
        mvc.perform(get("/api/recipes/1/details/1")).andExpect(status().isOk());
    }
}
