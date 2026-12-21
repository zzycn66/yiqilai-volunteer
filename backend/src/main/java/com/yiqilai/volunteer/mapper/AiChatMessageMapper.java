package com.yiqilai.volunteer.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yiqilai.volunteer.entity.AiChatMessage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AiChatMessageMapper extends BaseMapper<AiChatMessage> {
    @Select("SELECT COALESCE(MAX(seq_no), 0) FROM ai_chat_message WHERE session_id = #{sessionId}")
    int maxSeqNo(@Param("sessionId") Long sessionId);
}
