package com.example.project.domain.groupbuy.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.hibernate.annotations.DynamicUpdate;

import com.example.project.domain.fridge.domain.FoodCategory;
import com.example.project.global.controller.BaseTimeEntity;
import com.example.project.global.neighborhood.Neighborhood;
import com.example.project.member.domain.Users;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "groupbuy_posts")
@DynamicUpdate // 바뀐 컬럼만 저장. 글 수정이 그 사이 확정된 참여 인원·마감 상태를 옛 값으로 덮어쓰지 않게 한다.
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor // Builder 사용을 위해 추가
@Builder // Builder 패턴 활성화
public class GroupBuyPost extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long postId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private Users user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id", nullable = false)
    private FoodCategory category;

    @Column(nullable = false, length = 120)
    private String title;

    private String description;

    private int priceTotal;
    private String meetPlaceText;
    
    private LocalDate startdate;
    private LocalDate enddate;
    
    private Double lat; // 위도 (Latitude)
    private Double lng; // 경도 (Longitude)
    
    @Column(nullable = false)
    private String status = "OPEN";

    @OneToMany(mappedBy = "post", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<GroupBuyPostImage> images = new ArrayList<>();
    
 // GroupBuyPost.java 수정
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "neighborhood_id", nullable = false)
    private Neighborhood neighborhood;

 // GroupBuyPost.java 내부에 추가
    @Builder.Default
    @Column(nullable = false)
    private int maxParticipants = 15; // 기본 모집 정원 15명

    @Builder.Default
    @Column(nullable = false)
    private int currentParticipants = 1; // 현재 참여 인원 (작성자 포함 기본 1명)

    // 인원 증가 메서드
    public void incrementParticipants() {
        this.currentParticipants++;
    }

    /** 참여자가 빠졌다. 작성자는 그대로이므로 정원이 차서 닫혔던 글은 다시 연다. */
    public void participantLeft() {
        boolean wasFull = currentParticipants >= maxParticipants;
        currentParticipants--;
        if (wasFull && user.isEnabled()) status = "OPEN";
    }

    // 상태 변경 메서드
    public void updateStatus(String status) {
        this.status = status;
    }

    /**
     * 글 내용 수정. null(가격은 0 이하)로 온 값은 기존 값을 유지한다.
     */
    public void updateContent(FoodCategory category, String title, String description, int priceTotal,
            String meetPlaceText, LocalDate startdate, LocalDate enddate, Double lat, Double lng) {
        if (category != null) this.category = category;
        if (title != null) this.title = title;
        if (description != null) this.description = description;
        if (priceTotal > 0) this.priceTotal = priceTotal;
        if (meetPlaceText != null) this.meetPlaceText = meetPlaceText;
        if (startdate != null) this.startdate = startdate;
        if (enddate != null) this.enddate = enddate;
        if (lat != null) this.lat = lat;
        if (lng != null) this.lng = lng;
    }
    
    
}