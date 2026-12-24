package com.example.project.domain.expense.service;

import lombok.extern.slf4j.Slf4j;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;

import com.example.project.global.ai.AiServiceException;
import com.example.project.domain.expense.dto.ReceiptAnalysisResponse;
import com.example.project.global.config.OcrClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;

@Slf4j
@Component
@RequiredArgsConstructor
public class ReceiptGeminiClient {

    @Value("${google.gemini.api.key}")
    private String apiKey;
    
    @Value("${gemini.base-url}")
    private String baseUrl;

    @Value("${gemini.model}")
    private String model;

    private final OcrClient ocrClient;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate = new RestTemplate();

    public ReceiptAnalysisResponse analyzeReceiptImage(MultipartFile file) {
        try {
            log.debug("영수증 분석 1단계: OCR 텍스트 추출");
            String extractedText = ocrClient.getTextOnly(file);
            // 영수증 원문(구매 내역·카드 정보 등)은 로그에 남기지 않고 길이만 남긴다.
            log.debug("OCR 결과 길이={}", extractedText == null ? 0 : extractedText.length());

            if (extractedText == null || extractedText.trim().isEmpty() || extractedText.startsWith("Error:")) {
                log.warn("OCR 추출 실패(결과 길이={})", extractedText == null ? 0 : extractedText.length());
                throw new RuntimeException("OCR 결과가 유효하지 않음");
            }

            log.debug("영수증 분석 2단계: Gemini 요청 구성");
            String url = String.format("%s/v1beta/models/%s:generateContent?key=%s", baseUrl, model, apiKey);
         // 1. 현재 날짜와 시간 가져오기
            String today = LocalDate.now().toString(); // "2026-01-28"
            String now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"));
         // ReceiptGeminiClient.java 내부 프롬프트 부분 수정
            String prompt = """
                영수증 이미지를 분석하여 JSON으로 응답하세요. 
            	오늘 날짜는 %s입니다.
                [날짜 처리 원칙]
			    1. purchasedAt: 
			       - 추출된 구매 날짜가 오늘(%s)과 1년 이상 차이가 나면 오인식으로 간주하고, 오늘 일시인 '%s'로 설정하세요.
			    2. sellByDate & useByDate:
			       - 영수증에 유통기한이 없거나 이미 지난 날짜라면, 오늘(%s)을 기준으로 품목별(신선식품, 가공식품 등) 통상적인 기간을 더해 유추하세요.
			    [JSON 필드 구성]
                - items 리스트 내부 필수 필드:
                - storeName, totalAmount, purchasedAt(yyyy-MM-ddTHH:mm:ss), summaryMemo
                  1. itemName: 상품명 (* 별표나 그런거 없이 순수한 이름으로 출력하도록 하기)
                  2. unitAmount: 단가 (숫자)
                  3. quantity: 수량 (숫자)
                  4. amount: 용량 또는 단위 (예: "500g", "360ml", "1묶음"). 정보가 없으면 null.
                  5. price: 해당 항목 총액 (숫자)
                  6. category: 다음 중 하나 (MEAL, INGREDIENT, READY_MEAL, DRINK, ETC, PANTRY)
                  7. isFridgeTarget: 식재료로서 냉장고 보관 대상이면 true, 아니면 false
            	  8. subCategory: 식재료의 상세 분류 (예: 육류, 야채, 수산물, 조미료, 가공식품 등 문맥에 따라 분류)
            	  9. sellByDate: (yyyy-MM-dd). 
                  10. useByDate: (yyyy-MM-dd). 
                마크다운 없이 순수 JSON만 반환하세요.
                """.formatted(today, today, now, today);;
            // 추출된 텍스트를 프롬프트에 합침
            String finalPrompt = prompt + "\n\n[분석할 영수증 데이터]:\n" + extractedText;

            // JSON 규격 Map 생성
            Map<String, Object> requestBody = Map.of(
                "contents", List.of(
                    Map.of("parts", List.of(
                        Map.of("text", finalPrompt)
                    ))
                )
            );

            log.debug("영수증 분석 3단계: Gemini 호출 model={}", model);
            String responseStr = restTemplate.postForObject(url, requestBody, String.class);
            log.debug("Gemini 호출 성공");

            return parseGeminiResponse(responseStr);

        } catch (Exception e) {
            log.error("영수증 분석 실패: {}", e.getClass().getSimpleName(), e);
            throw new AiServiceException("영수증 분석 실패", e);
        }
    }

    private ReceiptAnalysisResponse parseGeminiResponse(String responseStr) {
        try {
            log.debug("영수증 분석 4단계: 응답 JSON 파싱");
            JsonNode root = objectMapper.readTree(responseStr);
            String jsonText = root.path("candidates").get(0)
                                  .path("content")
                                  .path("parts").get(0)
                                  .path("text").asText().trim();
            
            log.debug("AI 응답 길이={}", jsonText == null ? 0 : jsonText.length());
            
            // 마크다운 제거 (```json 또는 ``` 제거)
            if (jsonText.startsWith("```")) {
                jsonText = jsonText.replaceAll("(?s)```(?:json)?\\n?(.*?)\\n?```", "$1");
                log.debug("마크다운 제거 후 길이={}", jsonText.length());
            }
            
            ReceiptAnalysisResponse result = objectMapper.readValue(jsonText, ReceiptAnalysisResponse.class);
            log.debug("영수증 DTO 매핑 완료");
            
            return result;
        } catch (Exception e) {
            // 원본 응답에는 영수증 내용이 들어 있어 길이만 남긴다.
            log.error("Gemini 응답 JSON 파싱 실패(응답 길이={})", responseStr == null ? 0 : responseStr.length(), e);
            throw new AiServiceException("영수증 분석 응답을 읽지 못함", e);
        }
    }
}