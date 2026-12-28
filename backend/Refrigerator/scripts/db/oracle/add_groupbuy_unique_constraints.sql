-- 공구 참여자, 공구 채팅방, 채팅방 멤버가 두 번 저장되지 않게 한다.
-- Safe to run multiple times.

-- 1. 먼저 겹친 행이 있는지 본다. 세 조회가 모두 0행이어야 2번이 성공한다.
--    행이 있으면 ORA-02299 로 멈추고 자료는 바뀌지 않는다. 무엇을 남길지 정해 정리한 뒤 다시 실행한다.
SELECT POST_ID, USER_ID, COUNT(*) FROM GROUPBUY_PARTICIPANTS GROUP BY POST_ID, USER_ID HAVING COUNT(*) > 1;
SELECT POST_ID, COUNT(*) FROM CHAT_ROOMS WHERE POST_ID IS NOT NULL GROUP BY POST_ID HAVING COUNT(*) > 1;
SELECT ROOM_ID, USER_ID, COUNT(*) FROM CHAT_ROOM_MEMBERS GROUP BY ROOM_ID, USER_ID HAVING COUNT(*) > 1;

-- 2. 제약 추가
DECLARE
    PROCEDURE add_unique(p_table VARCHAR2, p_name VARCHAR2, p_columns VARCHAR2) IS
        v_count NUMBER;
    BEGIN
        SELECT COUNT(*) INTO v_count FROM USER_CONSTRAINTS WHERE CONSTRAINT_NAME = p_name;
        IF v_count = 0 THEN
            EXECUTE IMMEDIATE 'ALTER TABLE ' || p_table || ' ADD CONSTRAINT ' || p_name || ' UNIQUE (' || p_columns || ')';
        END IF;
    END;
BEGIN
    add_unique('GROUPBUY_PARTICIPANTS', 'UK_GROUPBUY_PARTICIPANT', 'POST_ID, USER_ID');
    add_unique('CHAT_ROOMS', 'UK_CHAT_ROOM_POST', 'POST_ID');
    add_unique('CHAT_ROOM_MEMBERS', 'UK_CHAT_ROOM_MEMBER', 'ROOM_ID, USER_ID');
END;
/

-- verify
SELECT TABLE_NAME, CONSTRAINT_NAME, STATUS
  FROM USER_CONSTRAINTS
 WHERE CONSTRAINT_NAME IN ('UK_GROUPBUY_PARTICIPANT', 'UK_CHAT_ROOM_POST', 'UK_CHAT_ROOM_MEMBER');
