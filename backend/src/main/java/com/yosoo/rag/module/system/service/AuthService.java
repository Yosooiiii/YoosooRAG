package com.yosoo.rag.module.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.JwtTokenProvider;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.system.dto.LoginRequest;
import com.yosoo.rag.module.system.dto.LoginResponse;
import com.yosoo.rag.module.system.entity.SysDept;
import com.yosoo.rag.module.system.entity.SysUser;
import com.yosoo.rag.module.system.mapper.SysDeptMapper;
import com.yosoo.rag.module.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 认证与基础组织架构服务
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final SysUserMapper userMapper;
    private final SysDeptMapper deptMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;

    public LoginResponse login(LoginRequest request) {
        SysUser user = userMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, request.getUsername())
        );
        if (user == null || !passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.AUTH_INVALID_CREDENTIALS);
        }
        if (!Boolean.TRUE.equals(user.getEnabled())) {
            throw new BusinessException(ErrorCode.AUTH_USER_DISABLED);
        }

        SysDept dept = deptMapper.selectById(user.getDeptId());
        LoginUser loginUser = LoginUser.builder()
                .userId(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .deptId(user.getDeptId())
                .roleCode(user.getRoleCode())
                .build();

        String token = jwtTokenProvider.generateToken(loginUser);
        return LoginResponse.builder()
                .token(token)
                .userId(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .deptId(user.getDeptId())
                .deptName(dept != null ? dept.getDeptName() : "")
                .roleCode(user.getRoleCode())
                .build();
    }

    public List<SysDept> listDepts() {
        return deptMapper.selectList(new LambdaQueryWrapper<SysDept>().orderByAsc(SysDept::getSortOrder));
    }
}
