package com.yosoo.rag.module.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.JwtTokenProvider;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.system.dto.ChangePasswordRequest;
import com.yosoo.rag.module.system.dto.LoginRequest;
import com.yosoo.rag.module.system.dto.LoginResponse;
import com.yosoo.rag.module.system.dto.ProfileUpdateRequest;
import com.yosoo.rag.module.system.dto.UserVO;
import com.yosoo.rag.module.system.entity.SysDept;
import com.yosoo.rag.module.system.entity.SysUser;
import com.yosoo.rag.module.system.mapper.SysDeptMapper;
import com.yosoo.rag.module.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final SysUserMapper userMapper;
    private final SysDeptMapper deptMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final AuditLogService auditLogService;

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
        auditLogService.record(loginUser, "SYSTEM", "LOGIN", String.valueOf(user.getId()), "用户登录: " + user.getUsername());

        return LoginResponse.builder()
                .token(token)
                .userId(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .email(user.getEmail())
                .phone(user.getPhone())
                .deptId(user.getDeptId())
                .deptName(dept != null ? dept.getDeptName() : "")
                .roleCode(user.getRoleCode())
                .build();
    }

    public UserVO getProfile(LoginUser currentUser) {
        SysUser user = userMapper.selectById(currentUser.getUserId());
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        return toUserVO(user);
    }

    @Transactional(rollbackFor = Exception.class)
    public UserVO updateProfile(LoginUser currentUser, ProfileUpdateRequest request) {
        SysUser user = userMapper.selectById(currentUser.getUserId());
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        user.setNickname(request.getNickname().trim());
        user.setEmail(request.getEmail());
        user.setPhone(request.getPhone());
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);

        auditLogService.record(currentUser, "SYSTEM", "UPDATE_PROFILE", String.valueOf(user.getId()), "更新个人资料");
        return toUserVO(user);
    }

    @Transactional(rollbackFor = Exception.class)
    public void changePassword(LoginUser currentUser, ChangePasswordRequest request) {
        SysUser user = userMapper.selectById(currentUser.getUserId());
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        if (!passwordEncoder.matches(request.getOldPassword(), user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "原密码不正确");
        }
        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);

        auditLogService.record(currentUser, "SYSTEM", "CHANGE_PASSWORD", String.valueOf(user.getId()), "修改个人密码");
    }

    public List<SysDept> listDepts() {
        return deptMapper.selectList(new LambdaQueryWrapper<SysDept>().orderByAsc(SysDept::getSortOrder, SysDept::getId));
    }

    private UserVO toUserVO(SysUser user) {
        SysDept dept = deptMapper.selectById(user.getDeptId());
        return UserVO.builder()
                .id(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .email(user.getEmail())
                .phone(user.getPhone())
                .deptId(user.getDeptId())
                .deptName(dept != null ? dept.getDeptName() : "")
                .roleCode(user.getRoleCode())
                .enabled(user.getEnabled())
                .createdAt(user.getCreatedAt())
                .build();
    }
}
