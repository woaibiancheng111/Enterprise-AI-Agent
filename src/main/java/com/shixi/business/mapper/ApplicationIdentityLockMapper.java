package com.shixi.business.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ApplicationIdentityLockMapper {

    @Insert("""
            INSERT INTO application_identity_locks (lock_kind, identity_key, application_id)
            VALUES (#{kind}, #{identityKey}, #{applicationId})
            """)
    int insert(@Param("kind") String kind,
               @Param("identityKey") String identityKey,
               @Param("applicationId") String applicationId);

    @Select("""
            SELECT application_id FROM application_identity_locks
            WHERE lock_kind = #{kind} AND identity_key = #{identityKey}
            """)
    String findApplicationId(@Param("kind") String kind, @Param("identityKey") String identityKey);

    @Select("""
            SELECT application_id FROM application_identity_locks
            WHERE lock_kind = #{kind} AND identity_key = #{identityKey}
            FOR UPDATE
            """)
    String lockApplicationId(@Param("kind") String kind, @Param("identityKey") String identityKey);

    @Delete("DELETE FROM application_identity_locks WHERE application_id = #{applicationId}")
    int deleteByApplicationId(@Param("applicationId") String applicationId);

    @Delete("""
            DELETE FROM application_identity_locks
            WHERE lock_kind = #{kind} AND identity_key = #{identityKey}
            """)
    int deleteKey(@Param("kind") String kind, @Param("identityKey") String identityKey);

    @Delete("""
            DELETE FROM application_identity_locks
            WHERE lock_kind = #{kind} AND application_id = #{applicationId}
            """)
    int deleteKind(@Param("kind") String kind, @Param("applicationId") String applicationId);
}
