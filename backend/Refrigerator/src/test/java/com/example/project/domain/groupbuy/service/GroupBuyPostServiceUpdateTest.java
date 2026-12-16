package com.example.project.domain.groupbuy.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.multipart.MultipartFile;

import com.example.project.domain.fridge.domain.FoodCategory;
import com.example.project.domain.fridge.repository.FoodCategoryRepository;
import com.example.project.domain.groupbuy.domain.GroupBuyPost;
import com.example.project.domain.groupbuy.dto.GroupBuyPostCreateRequest;
import com.example.project.domain.groupbuy.repository.GroupBuyParticipantRepository;
import com.example.project.domain.groupbuy.repository.GroupBuyPostImageRepository;
import com.example.project.domain.groupbuy.repository.GroupBuyPostRepository;
import com.example.project.domain.groupbuy.repository.PostFavoriteRepository;
import com.example.project.global.image.S3ImageService;
import com.example.project.global.neighborhood.NeighborhoodRepository;
import com.example.project.member.domain.Users;
import com.example.project.member.repository.UsersRepository;

@ExtendWith(MockitoExtension.class)
class GroupBuyPostServiceUpdateTest {

    @Mock private GroupBuyPostRepository postRepository;
    @Mock private UsersRepository usersRepository;
    @Mock private FoodCategoryRepository categoryRepository;
    @Mock private NeighborhoodRepository neighborhoodRepository;
    @Mock private PostFavoriteRepository favoriteRepository;
    @Mock private GroupBuyParticipantRepository participantRepository;
    @Mock private S3ImageService s3ImageService;
    @Mock private GroupBuyPostImageRepository imageRepository;

    @InjectMocks private GroupBuyPostService service;

    private final Users owner = Users.builder().userId(7L).build();
    private final Users other = Users.builder().userId(8L).build();

    private GroupBuyPost post() {
        return GroupBuyPost.builder().postId(1L).user(owner).title("원래 제목").description("원래 설명")
                .priceTotal(10000).meetPlaceText("원래 장소").status("OPEN").build();
    }

    private GroupBuyPostCreateRequest request() {
        return new GroupBuyPostCreateRequest("새 제목", "새 설명", 20000, "새 장소", null,
                LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 10), 37.5, 127.0);
    }

    private List<MultipartFile> files() {
        return List.of(new MockMultipartFile("files", "a.jpg", "image/jpeg", new byte[] {1}));
    }

    @Test
    void 작성자가_아니면_수정할_수_없고_이미지도_건드리지_않는다() {
        GroupBuyPost post = post();
        when(postRepository.findById(1L)).thenReturn(Optional.of(post));

        assertThatThrownBy(() -> service.updatePostWithImages(1L, request(), files(), other))
                .isInstanceOf(AccessDeniedException.class);

        assertThat(post.getTitle()).isEqualTo("원래 제목");
        verify(s3ImageService, never()).upload(any(), anyString());
        verify(s3ImageService, never()).delete(anyString());
        verify(imageRepository, never()).deleteAllInBatch(any());
    }

    @Test
    void 로그인하지_않으면_수정할_수_없다() {
        when(postRepository.findById(1L)).thenReturn(Optional.of(post()));

        assertThatThrownBy(() -> service.updatePostWithImages(1L, request(), null, null))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void 작성자는_글_내용을_수정한다() {
        GroupBuyPost post = post();
        when(postRepository.findById(1L)).thenReturn(Optional.of(post));

        service.updatePostWithImages(1L, request(), null, owner);

        assertThat(post.getTitle()).isEqualTo("새 제목");
        assertThat(post.getDescription()).isEqualTo("새 설명");
        assertThat(post.getPriceTotal()).isEqualTo(20000);
        assertThat(post.getMeetPlaceText()).isEqualTo("새 장소");
        assertThat(post.getEnddate()).isEqualTo(LocalDate.of(2027, 1, 10));
    }

    @Test
    void 카테고리를_보내면_바꾸고_비운_값은_유지한다() {
        GroupBuyPost post = post();
        FoodCategory category = mock(FoodCategory.class);
        when(postRepository.findById(1L)).thenReturn(Optional.of(post));
        when(categoryRepository.findById(3L)).thenReturn(Optional.of(category));
        GroupBuyPostCreateRequest partial = new GroupBuyPostCreateRequest(null, null, 0, null, 3L,
                null, null, null, null);

        service.updatePostWithImages(1L, partial, null, owner);

        assertThat(post.getCategory()).isSameAs(category);
        assertThat(post.getTitle()).isEqualTo("원래 제목");
        assertThat(post.getPriceTotal()).isEqualTo(10000);
    }
}
