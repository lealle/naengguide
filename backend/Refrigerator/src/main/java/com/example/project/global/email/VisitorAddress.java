package com.example.project.global.email;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 인증번호를 요청한 쪽의 접속 주소. 한 사람이 이메일을 바꿔 가며 전체 상한을 다 쓰지 못하게 셀 때 쓴다.
 * 프록시 뒤에 둘 때는 server.forward-headers-strategy=native 로 실제 주소를 받는다.
 */
final class VisitorAddress {

    /** 이름이 섞인 값을 주소로 바꾸면 DNS 를 조회하므로, 숫자로 적은 주소만 받는다. */
    private static final Pattern LITERAL = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}|[0-9a-fA-F:]*:[0-9a-fA-F:.]*(%\\w+)?");
    private static final int IPV6_NETWORK_BYTES = 8;

    private VisitorAddress() {
    }

    /**
     * IPv4 는 주소 그대로, IPv6 는 한 회선이 통째로 받는 앞 64비트.
     * 사설 주소와 알 수 없는 주소는 null 이고 세지 않는다. 프록시의 주소를 한 사람으로 세면 모두가 막히기 때문이다.
     */
    static String of(HttpServletRequest request) {
        String address = request.getRemoteAddr();
        if (address == null || !LITERAL.matcher(address).matches()) {
            return null;
        }
        try {
            InetAddress parsed = InetAddress.getByName(address);
            if (isPrivate(parsed)) {
                return null;
            }
            return parsed instanceof Inet6Address
                    ? HexFormat.of().formatHex(Arrays.copyOf(parsed.getAddress(), IPV6_NETWORK_BYTES)) + "/64"
                    : parsed.getHostAddress();
        } catch (UnknownHostException e) {
            return null;
        }
    }

    private static boolean isPrivate(InetAddress address) {
        return address.isLoopbackAddress() || address.isAnyLocalAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address instanceof Inet6Address && (address.getAddress()[0] & 0xfe) == 0xfc; // fc00::/7
    }
}
