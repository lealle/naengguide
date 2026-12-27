package com.example.project.global.email;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

class VisitorAddressTest {

    @ParameterizedTest
    @DisplayName("공인 IPv4 는 그대로, IPv6 는 앞 64비트가 같으면 한 사람으로 본다")
    @CsvSource({
            "203.0.113.7, 203.0.113.7",
            "::ffff:203.0.113.7, 203.0.113.7",
            "2001:db8:1:2::1, 20010db800010002/64",
            "2001:db8:1:2:ffff:ffff:ffff:ffff, 20010db800010002/64",
            "2001:db8:1:3::1, 20010db800010003/64"
    })
    void publicAddresses(String address, String visitor) {
        assertThat(visitorAt(address)).isEqualTo(visitor);
    }

    @ParameterizedTest
    @DisplayName("사설 주소와 알 수 없는 주소는 세지 않는다. 프록시의 주소를 한 사람으로 세면 모두가 막힌다")
    @ValueSource(strings = { "127.0.0.1", "10.0.0.5", "172.16.3.4", "192.168.0.9", "::1", "fd00::1", "fe80::1",
            "0.0.0.0", "999.1.1.1", "203.0.113.7:4711", "unknown", "example.com", "" })
    void sharedOrUnknownAddresses(String address) {
        assertThat(visitorAt(address)).isNull();
    }

    private static String visitorAt(String address) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(address);
        return VisitorAddress.of(request);
    }
}
