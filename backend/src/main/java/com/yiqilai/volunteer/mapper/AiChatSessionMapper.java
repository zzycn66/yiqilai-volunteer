package com.yiqilai.volunteer.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yiqilai.volunteer.entity.AiChatSession;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AiChatSessionMapper extends BaseMapper<AiChatSession> {
    @Select("SELECT * FROM ai_chat_session WHERE session_key = #{sessionKey} AND user_id = #{userId} LIMIT 1")
    AiChatSession selectByKeyAndUser(@Param("sessionKey") String sessionKey, @Param("userId") Long userId);

    @Select("SELECT * FROM ai_chat_session WHERE session_key = #{sessionKey} AND user_id = #{userId} LIMIT 1 FOR UPDATE")
    AiChatSession lockByKeyAndUser(@Param("sessionKey") String sessionKey, @Param("userId") Long userId);

    @Update("UPDATE ai_chat_session SET status = 'ARCHIVED' WHERE id = #{id} AND status = 'ACTIVE'")
    int archive(@Param("id") Long id);

    @Update("UPDATE ai_chat_session SET last_active_at = #{now} WHERE id = #{id}")
    int touch(@Param("id") Long id, @Param("now") java.time.Instant now);
}
