package com.example.project.security.auth;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class GoogleRegisterRequest {
    private String idToken; // 구글 로그인 때 받은 ID 토큰. 가입할 이메일은 이 토큰에서만 읽는다
    private String email;
    private String nickname;
    private String gender; // Added
    private Integer age; // Added
    private String zipcode; // Added
    private String addressBase; // Added
    private String addressDetail; // Added
    private Integer monthlyFoodBudget; // Added
    
  private Long neighborhoodId; // 선택한 5자리 동네 ID 추가

}
