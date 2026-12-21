package com.yiqilai.volunteer.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yiqilai.volunteer.entity.AiPendingAction;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

@Mapper
public interface AiPendingActionMapper extends BaseMapper<AiPendingAction> {
    @Select("SELECT * FROM ai_pending_action WHERE action_key = #{actionKey} FOR UPDATE")
    AiPendingAction lockByActionKey(@Param("actionKey") String actionKey);

    @Select("SELECT * FROM ai_pending_action WHERE action_key = #{actionKey} LIMIT 1")
    AiPendingAction selectByActionKey(@Param("actionKey") String actionKey);

    @Select("SELECT * FROM ai_pending_action WHERE user_id = #{userId} AND session_id = #{sessionId} AND tool_name = #{toolName} AND intent_hash = #{intentHash} AND status = 'PENDING' LIMIT 1")
    AiPendingAction selectReusable(@Param("userId") Long userId, @Param("sessionId") Long sessionId,
                                   @Param("toolName") String toolName, @Param("intentHash") String intentHash);

    @Update("UPDATE ai_pending_action SET status = 'EXPIRED' WHERE id = #{id} AND status = 'PENDING'")
    int markExpired(@Param("id") Long id);

    @Update("""
            UPDATE ai_pending_action SET status = 'CONFIRMED', confirmed_at = #{now}, result_resource_type = #{resourceType},
              result_resource_id = #{resourceId}, result_json = #{resultJson}, error_code = NULL, error_message = NULL
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int markConfirmed(@Param("id") Long id, @Param("now") Instant now, @Param("resourceType") String resourceType,
                      @Param("resourceId") String resourceId, @Param("resultJson") String resultJson);

    @Update("""
            UPDATE ai_pending_action SET status = 'FAILED', error_code = #{errorCode}, error_message = #{errorMessage}
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int markFailed(@Param("id") Long id, @Param("errorCode") String errorCode, @Param("errorMessage") String errorMessage);

    @Update("UPDATE ai_pending_action SET status = 'CANCELLED' WHERE id = #{id} AND status = 'PENDING'")
    int markCancelled(@Param("id") Long id);

    @Select("SELECT id FROM ai_pending_action WHERE status = 'PENDING' AND expires_at < #{now} ORDER BY expires_at LIMIT 500")
    List<Long> findExpiredIds(@Param("now") Instant now);

    @Update("DELETE FROM ai_pending_action WHERE status IN ('EXPIRED', 'CANCELLED', 'FAILED') AND expires_at < #{before}")
    int cleanupTerminal(@Param("before") Instant before);
}
