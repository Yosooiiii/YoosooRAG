package com.yosoo.rag.module.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.system.dto.DeptAdminRequest;
import com.yosoo.rag.module.system.dto.UserAdminRequest;
import com.yosoo.rag.module.system.dto.UserVO;
import com.yosoo.rag.module.system.entity.SysAuditLog;
import com.yosoo.rag.module.system.entity.SysConfig;
import com.yosoo.rag.module.system.entity.SysDept;
import com.yosoo.rag.module.system.entity.SysUser;
import com.yosoo.rag.module.system.mapper.SysDeptMapper;
import com.yosoo.rag.module.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AdminService {

    private final SysUserMapper userMapper;
    private final SysDeptMapper deptMapper;
    private final SysConfigService configService;
    private final AuditLogService auditLogService;
    private final PasswordEncoder passwordEncoder;

    public List<UserVO> listUsers(String keyword, Long deptId) {
        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<SysUser>()
                .orderByAsc(SysUser::getId);
        if (deptId != null) {
            wrapper.eq(SysUser::getDeptId, deptId);
        }
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(SysUser::getUsername, keyword)
                    .or().like(SysUser::getNickname, keyword)
                    .or().like(SysUser::getEmail, keyword)
                    .or().like(SysUser::getPhone, keyword));
        }

        Map<Long, String> deptMap = deptMapper.selectList(null).stream()
                .collect(Collectors.toMap(SysDept::getId, SysDept::getDeptName, (a, b) -> a));

        return userMapper.selectList(wrapper).stream()
                .map(u -> toUserVO(u, deptMap.getOrDefault(u.getDeptId(), "")))
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public UserVO createUser(UserAdminRequest req, LoginUser operator) {
        if (!StringUtils.hasText(req.getUsername()) || !StringUtils.hasText(req.getNickname()) || req.getDeptId() == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "用户名、昵称和所属部门不能为空");
        }
        String username = req.getUsername().trim();
        Long exists = userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username));
        if (exists != null && exists > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "用户名已存在");
        }
        SysDept dept = deptMapper.selectById(req.getDeptId());
        if (dept == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "所属部门不存在");
        }

        LocalDateTime now = LocalDateTime.now();
        String rawPassword = StringUtils.hasText(req.getPassword()) ? req.getPassword() : "123456";
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setNickname(req.getNickname().trim());
        user.setEmail(req.getEmail());
        user.setPhone(req.getPhone());
        user.setDeptId(req.getDeptId());
        user.setRoleCode(StringUtils.hasText(req.getRoleCode()) ? req.getRoleCode().trim().toUpperCase() : "EMPLOYEE");
        user.setEnabled(req.getEnabled() != null ? req.getEnabled() : Boolean.TRUE);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        userMapper.insert(user);

        auditLogService.record(operator, "ADMIN", "CREATE_USER", String.valueOf(user.getId()),
                "新增用户: " + user.getUsername() + " (" + user.getRoleCode() + ")");
        return toUserVO(user, dept.getDeptName());
    }

    @Transactional(rollbackFor = Exception.class)
    public UserVO updateUser(Long id, UserAdminRequest req, LoginUser operator) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }

        String nextRole = StringUtils.hasText(req.getRoleCode()) ? req.getRoleCode().trim().toUpperCase() : user.getRoleCode();
        Boolean nextEnabled = req.getEnabled() != null ? req.getEnabled() : user.getEnabled();
        if (operator.getUserId().equals(id) && !Boolean.TRUE.equals(nextEnabled)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能禁用当前登录账号");
        }
        if ("ADMIN".equalsIgnoreCase(user.getRoleCode())
                && (!"ADMIN".equalsIgnoreCase(nextRole) || !Boolean.TRUE.equals(nextEnabled))) {
            Long otherAdmins = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                    .eq(SysUser::getRoleCode, "ADMIN")
                    .eq(SysUser::getEnabled, true)
                    .ne(SysUser::getId, id));
            if (otherAdmins == null || otherAdmins == 0) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "系统至少保留一个启用的管理员账号");
            }
        }

        if (req.getDeptId() != null) {
            if (deptMapper.selectById(req.getDeptId()) == null) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "所属部门不存在");
            }
            user.setDeptId(req.getDeptId());
        }
        if (StringUtils.hasText(req.getNickname())) {
            user.setNickname(req.getNickname().trim());
        }
        if (req.getEmail() != null) {
            user.setEmail(req.getEmail());
        }
        if (req.getPhone() != null) {
            user.setPhone(req.getPhone());
        }
        user.setRoleCode(nextRole);
        user.setEnabled(nextEnabled);
        if (StringUtils.hasText(req.getPassword())) {
            user.setPasswordHash(passwordEncoder.encode(req.getPassword()));
        }
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);

        auditLogService.record(operator, "ADMIN", "UPDATE_USER", String.valueOf(user.getId()),
                "编辑用户: " + user.getUsername());
        SysDept dept = deptMapper.selectById(user.getDeptId());
        return toUserVO(user, dept != null ? dept.getDeptName() : "");
    }

    @Transactional(rollbackFor = Exception.class)
    public void resetPassword(Long id, String newPassword, LoginUser operator) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        String rawPwd = StringUtils.hasText(newPassword) ? newPassword : "123456";
        user.setPasswordHash(passwordEncoder.encode(rawPwd));
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);

        auditLogService.record(operator, "ADMIN", "RESET_PASSWORD", String.valueOf(user.getId()),
                "重置用户密码: " + user.getUsername());
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteUser(Long id, LoginUser operator) {
        if (operator.getUserId().equals(id)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能删除当前登录账号");
        }
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        if ("ADMIN".equalsIgnoreCase(user.getRoleCode())) {
            Long adminCount = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                    .eq(SysUser::getRoleCode, "ADMIN"));
            if (adminCount == null || adminCount <= 1) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "不能删除最后一个管理员账号");
            }
        }
        userMapper.deleteById(id);
        auditLogService.record(operator, "ADMIN", "DELETE_USER", String.valueOf(id),
                "删除用户: " + user.getUsername());
    }

    public List<SysDept> listDepts() {
        return deptMapper.selectList(new LambdaQueryWrapper<SysDept>().orderByAsc(SysDept::getSortOrder, SysDept::getId));
    }

    @Transactional(rollbackFor = Exception.class)
    public SysDept createDept(DeptAdminRequest req, LoginUser operator) {
        if (!StringUtils.hasText(req.getDeptCode())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "部门编码不能为空");
        }
        String code = req.getDeptCode().trim();
        Long exists = deptMapper.selectCount(new LambdaQueryWrapper<SysDept>().eq(SysDept::getDeptCode, code));
        if (exists != null && exists > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "部门编码已存在");
        }

        LocalDateTime now = LocalDateTime.now();
        SysDept dept = new SysDept();
        dept.setParentId(req.getParentId() != null ? req.getParentId() : 0L);
        dept.setDeptName(req.getDeptName().trim());
        dept.setDeptCode(code);
        dept.setLeaderName(req.getLeaderName());
        dept.setSortOrder(req.getSortOrder() != null ? req.getSortOrder() : 0);
        dept.setCreatedAt(now);
        dept.setUpdatedAt(now);
        deptMapper.insert(dept);

        auditLogService.record(operator, "ADMIN", "CREATE_DEPT", String.valueOf(dept.getId()),
                "新增部门: " + dept.getDeptName());
        return dept;
    }

    @Transactional(rollbackFor = Exception.class)
    public SysDept updateDept(Long id, DeptAdminRequest req, LoginUser operator) {
        SysDept dept = deptMapper.selectById(id);
        if (dept == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "部门不存在");
        }
        if (req.getParentId() != null) {
            if (id.equals(req.getParentId())) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "上级部门不能为自身");
            }
            dept.setParentId(req.getParentId());
        }
        if (StringUtils.hasText(req.getDeptCode())) {
            String code = req.getDeptCode().trim();
            if (!code.equals(dept.getDeptCode())) {
                Long exists = deptMapper.selectCount(new LambdaQueryWrapper<SysDept>()
                        .eq(SysDept::getDeptCode, code)
                        .ne(SysDept::getId, id));
                if (exists != null && exists > 0) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "部门编码已存在");
                }
                dept.setDeptCode(code);
            }
        }
        dept.setDeptName(req.getDeptName().trim());
        if (req.getLeaderName() != null) {
            dept.setLeaderName(req.getLeaderName());
        }
        if (req.getSortOrder() != null) {
            dept.setSortOrder(req.getSortOrder());
        }
        dept.setUpdatedAt(LocalDateTime.now());
        deptMapper.updateById(dept);

        auditLogService.record(operator, "ADMIN", "UPDATE_DEPT", String.valueOf(dept.getId()),
                "编辑部门: " + dept.getDeptName());
        return dept;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDept(Long id, LoginUser operator) {
        SysDept dept = deptMapper.selectById(id);
        if (dept == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "部门不存在");
        }
        Long userCount = userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getDeptId, id));
        if (userCount != null && userCount > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "该部门下仍存在员工，无法删除");
        }
        Long childCount = deptMapper.selectCount(new LambdaQueryWrapper<SysDept>().eq(SysDept::getParentId, id));
        if (childCount != null && childCount > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "该部门下仍存在子部门，无法删除");
        }
        deptMapper.deleteById(id);
        auditLogService.record(operator, "ADMIN", "DELETE_DEPT", String.valueOf(id),
                "删除部门: " + dept.getDeptName());
    }

    public List<SysConfig> listConfigs() {
        return configService.listAll();
    }

    @Transactional(rollbackFor = Exception.class)
    public List<SysConfig> updateConfigs(Map<String, String> updates, LoginUser operator) {
        if (updates == null || updates.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "配置更新内容不能为空");
        }
        configService.batchUpdate(updates, operator.getUsername());
        auditLogService.record(operator, "ADMIN", "UPDATE_CONFIG", String.join(",", updates.keySet()),
                "批量更新系统参数 (" + updates.size() + " 项)");
        return configService.listAll();
    }

    public List<SysAuditLog> queryAuditLogs(String module, String keyword, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        return auditLogService.query(module, keyword, safeLimit);
    }

    private UserVO toUserVO(SysUser user, String deptName) {
        return UserVO.builder()
                .id(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .email(user.getEmail())
                .phone(user.getPhone())
                .deptId(user.getDeptId())
                .deptName(deptName)
                .roleCode(user.getRoleCode())
                .enabled(user.getEnabled())
                .createdAt(user.getCreatedAt())
                .build();
    }
}
