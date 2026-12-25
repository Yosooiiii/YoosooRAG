package com.yosoo.rag.module.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.api.PageResult;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.system.dto.ConfigCreateRequest;
import com.yosoo.rag.module.system.dto.DeptAdminRequest;
import com.yosoo.rag.module.system.dto.DeptTreeVO;
import com.yosoo.rag.module.system.dto.DictDataRequest;
import com.yosoo.rag.module.system.dto.DictTypeRequest;
import com.yosoo.rag.module.system.dto.MenuRequest;
import com.yosoo.rag.module.system.dto.MenuTreeVO;
import com.yosoo.rag.module.system.dto.RoleMenuAssignRequest;
import com.yosoo.rag.module.system.dto.RoleRequest;
import com.yosoo.rag.module.system.dto.UserAdminRequest;
import com.yosoo.rag.module.system.dto.UserVO;
import com.yosoo.rag.module.system.entity.SysAuditLog;
import com.yosoo.rag.module.system.entity.SysConfig;
import com.yosoo.rag.module.system.entity.SysDept;
import com.yosoo.rag.module.system.entity.SysDictData;
import com.yosoo.rag.module.system.entity.SysDictType;
import com.yosoo.rag.module.system.entity.SysMenu;
import com.yosoo.rag.module.system.entity.SysRole;
import com.yosoo.rag.module.system.entity.SysRoleMenu;
import com.yosoo.rag.module.system.entity.SysUser;
import com.yosoo.rag.module.system.mapper.SysDeptMapper;
import com.yosoo.rag.module.system.mapper.SysDictDataMapper;
import com.yosoo.rag.module.system.mapper.SysDictTypeMapper;
import com.yosoo.rag.module.system.mapper.SysMenuMapper;
import com.yosoo.rag.module.system.mapper.SysRoleMapper;
import com.yosoo.rag.module.system.mapper.SysRoleMenuMapper;
import com.yosoo.rag.module.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AdminService {

    private static final String DICT_CACHE = "sys:dict";

    private final SysUserMapper userMapper;
    private final SysDeptMapper deptMapper;
    private final SysRoleMapper roleMapper;
    private final SysMenuMapper menuMapper;
    private final SysRoleMenuMapper roleMenuMapper;
    private final SysDictTypeMapper dictTypeMapper;
    private final SysDictDataMapper dictDataMapper;
    private final SysConfigService configService;
    private final AuditLogService auditLogService;
    private final OnlineSessionService onlineSessionService;
    private final PasswordEncoder passwordEncoder;
    private final CacheManager cacheManager;

    public List<UserVO> listUsers(String keyword, Long deptId) {
        return pageUsers(deptId, keyword, null, null, 1, 500).getRecords();
    }

    public PageResult<UserVO> pageUsers(Long deptId, String keyword, String roleCode, Boolean enabled, int pageNum, int pageSize) {
        int safePage = Math.max(1, pageNum);
        int safeSize = Math.max(1, Math.min(pageSize, 100));

        List<SysDept> allDepts = deptMapper.selectList(null);
        Map<Long, String> deptMap = allDepts.stream()
                .collect(Collectors.toMap(SysDept::getId, SysDept::getDeptName, (a, b) -> a));

        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<SysUser>()
                .orderByAsc(SysUser::getId);
        if (deptId != null) {
            Set<Long> deptIds = collectDescendantDeptIds(deptId, allDepts);
            wrapper.in(SysUser::getDeptId, deptIds);
        }
        if (StringUtils.hasText(roleCode)) {
            wrapper.eq(SysUser::getRoleCode, roleCode.trim().toUpperCase());
        }
        if (enabled != null) {
            wrapper.eq(SysUser::getEnabled, enabled);
        }
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(SysUser::getUsername, kw)
                    .or().like(SysUser::getNickname, kw)
                    .or().like(SysUser::getEmail, kw)
                    .or().like(SysUser::getPhone, kw));
        }

        Page<SysUser> page = userMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        List<UserVO> records = page.getRecords().stream()
                .map(u -> toUserVO(u, deptMap.getOrDefault(u.getDeptId(), "")))
                .toList();
        return PageResult.of(records, page.getTotal(), safePage, safeSize);
    }

    private Set<Long> collectDescendantDeptIds(Long rootId, List<SysDept> allDepts) {
        Map<Long, List<Long>> childrenMap = new HashMap<>();
        for (SysDept d : allDepts) {
            long pid = d.getParentId() != null ? d.getParentId() : 0L;
            childrenMap.computeIfAbsent(pid, k -> new ArrayList<>()).add(d.getId());
        }
        Set<Long> result = new LinkedHashSet<>();
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(rootId);
        while (!queue.isEmpty()) {
            Long current = queue.poll();
            if (result.add(current)) {
                List<Long> children = childrenMap.get(current);
                if (children != null) {
                    queue.addAll(children);
                }
            }
        }
        return result;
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
        validatePasswordComplexity(rawPassword);
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setNickname(req.getNickname().trim());
        user.setEmail(req.getEmail());
        user.setPhone(req.getPhone());
        user.setDeptId(req.getDeptId());
        user.setRoleCode(StringUtils.hasText(req.getRoleCode()) ? req.getRoleCode().trim().toUpperCase() : "EMPLOYEE");
        user.setEnabled(req.getEnabled() != null ? req.getEnabled() : Boolean.TRUE);
        user.setLoginFailCount(0);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        userMapper.insert(user);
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

        if (!Boolean.TRUE.equals(nextEnabled)) {
            onlineSessionService.revokeUserSessions(id);
        }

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
        onlineSessionService.revokeUserSessions(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void unlockUser(Long id, LoginUser operator) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, id)
                .set(SysUser::getLoginFailCount, 0)
                .set(SysUser::getLockedUntil, null)
                .set(SysUser::getUpdatedAt, LocalDateTime.now()));
        auditLogService.record(operator, "ADMIN", "UNLOCK_USER", String.valueOf(id),
                "解除账号锁定: " + user.getUsername());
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
        onlineSessionService.revokeUserSessions(id);
        userMapper.deleteById(id);
    }

    public String getUserImportTemplate() {
        return "\uFEFFusername,nickname,deptCode,roleCode,email,phone,password\n"
                + "zhangsan,张三,RD,EMPLOYEE,zhangsan@yosoo.com,13800138001,Pass1234\n";
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importUsersCsv(MultipartFile file, LoginUser operator) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "导入 CSV 文件不能为空");
        }
        String content;
        try {
            content = new String(file.getBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "读取 CSV 文件失败: " + ex.getMessage());
        }
        if (content.startsWith("\uFEFF")) {
            content = content.substring(1);
        }

        Map<String, Long> deptByCode = new HashMap<>();
        for (SysDept d : deptMapper.selectList(null)) {
            if (StringUtils.hasText(d.getDeptCode())) {
                deptByCode.put(d.getDeptCode().trim().toUpperCase(), d.getId());
            }
        }
        Set<String> existingUsernames = userMapper.selectList(null).stream()
                .map(SysUser::getUsername)
                .filter(StringUtils::hasText)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        String[] lines = content.split("\\r?\\n");
        int imported = 0;
        int skipped = 0;
        List<String> errors = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        boolean headerChecked = false;

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) {
                continue;
            }
            if (!headerChecked) {
                headerChecked = true;
                if (line.toLowerCase().startsWith("username,")) {
                    continue;
                }
            }
            int lineNo = i + 1;
            String[] cols = parseCsvLine(line);
            String username = col(cols, 0);
            String nickname = col(cols, 1);
            String deptCode = col(cols, 2);
            String roleCode = col(cols, 3);
            String email = col(cols, 4);
            String phone = col(cols, 5);
            String rawPassword = col(cols, 6);

            if (!StringUtils.hasText(username) || !StringUtils.hasText(nickname)) {
                skipped++;
                errors.add("第 " + lineNo + " 行: 用户名或昵称不能为空");
                continue;
            }
            if (existingUsernames.contains(username)) {
                skipped++;
                errors.add("第 " + lineNo + " 行: 用户名已存在 (" + username + ")");
                continue;
            }
            Long deptId = StringUtils.hasText(deptCode) ? deptByCode.get(deptCode.toUpperCase()) : null;
            if (deptId == null) {
                skipped++;
                errors.add("第 " + lineNo + " 行: 部门编码不存在 (" + deptCode + ")");
                continue;
            }
            String pwd = StringUtils.hasText(rawPassword) ? rawPassword : "123456";
            try {
                validatePasswordComplexity(pwd);
            } catch (BusinessException ex) {
                skipped++;
                errors.add("第 " + lineNo + " 行: " + ex.getMessage());
                continue;
            }

            SysUser user = new SysUser();
            user.setUsername(username);
            user.setPasswordHash(passwordEncoder.encode(pwd));
            user.setNickname(nickname);
            user.setDeptId(deptId);
            user.setRoleCode(StringUtils.hasText(roleCode) ? roleCode.toUpperCase() : "EMPLOYEE");
            user.setEmail(StringUtils.hasText(email) ? email : null);
            user.setPhone(StringUtils.hasText(phone) ? phone : null);
            user.setEnabled(Boolean.TRUE);
            user.setLoginFailCount(0);
            user.setCreatedAt(now);
            user.setUpdatedAt(now);
            userMapper.insert(user);

            existingUsernames.add(username);
            imported++;
        }

        return Map.of("imported", imported, "skipped", skipped, "errors", errors);
    }

    private String[] parseCsvLine(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    sb.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == ',' && !inQuotes) {
                cells.add(sb.toString().trim());
                sb.setLength(0);
            } else {
                sb.append(c);
            }
        }
        cells.add(sb.toString().trim());
        return cells.toArray(new String[0]);
    }

    private String col(String[] cols, int idx) {
        return idx < cols.length ? cols[idx] : "";
    }

    public List<SysDept> listDepts() {
        return deptMapper.selectList(new LambdaQueryWrapper<SysDept>()
                .orderByAsc(SysDept::getSortOrder, SysDept::getId));
    }

    public List<DeptTreeVO> getDeptTree() {
        List<SysDept> depts = listDepts();
        Map<Long, Long> userCountMap = userMapper.selectList(null).stream()
                .filter(u -> u.getDeptId() != null)
                .collect(Collectors.groupingBy(SysUser::getDeptId, Collectors.counting()));

        Map<Long, DeptTreeVO> nodeMap = new LinkedHashMap<>();
        for (SysDept d : depts) {
            nodeMap.put(d.getId(), DeptTreeVO.builder()
                    .id(d.getId())
                    .parentId(d.getParentId() != null ? d.getParentId() : 0L)
                    .deptName(d.getDeptName())
                    .deptCode(d.getDeptCode())
                    .leaderName(d.getLeaderName())
                    .sortOrder(d.getSortOrder())
                    .userCount(userCountMap.getOrDefault(d.getId(), 0L))
                    .children(new ArrayList<>())
                    .build());
        }
        List<DeptTreeVO> roots = new ArrayList<>();
        for (DeptTreeVO node : nodeMap.values()) {
            DeptTreeVO parent = nodeMap.get(node.getParentId());
            if (parent != null) {
                parent.getChildren().add(node);
            } else {
                roots.add(node);
            }
        }
        return roots;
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
            Set<Long> descendants = collectDescendantDeptIds(id, listDepts());
            if (descendants.contains(req.getParentId())) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "上级部门不能设为当前部门的子部门");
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
    }

    public List<SysConfig> listConfigs() {
        return configService.listAll();
    }

    @Transactional(rollbackFor = Exception.class)
    public SysConfig createConfig(ConfigCreateRequest req, LoginUser operator) {
        return configService.createConfig(req, operator.getUsername());
    }

    @Transactional(rollbackFor = Exception.class)
    public List<SysConfig> updateConfigs(Map<String, String> updates, LoginUser operator) {
        if (updates == null || updates.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "配置更新内容不能为空");
        }
        configService.batchUpdate(updates, operator.getUsername());
        return configService.listAll();
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteConfig(Long id, LoginUser operator) {
        configService.deleteConfig(id);
    }

    public void refreshConfigCache(LoginUser operator) {
        configService.refreshCache();
    }

    public List<SysAuditLog> queryAuditLogs(String module, String keyword, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        return auditLogService.query(module, keyword, safeLimit);
    }

    public PageResult<SysAuditLog> pageAuditLogs(String module, String status, String keyword, int pageNum, int pageSize) {
        return auditLogService.queryPage(module, status, keyword, pageNum, pageSize);
    }

    public List<SysRole> listRoles() {
        return roleMapper.selectList(new LambdaQueryWrapper<SysRole>()
                .orderByAsc(SysRole::getSortOrder, SysRole::getId));
    }

    @Transactional(rollbackFor = Exception.class)
    public SysRole createRole(RoleRequest req, LoginUser operator) {
        if (!StringUtils.hasText(req.getRoleCode())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "角色编码不能为空");
        }
        String code = req.getRoleCode().trim().toUpperCase();
        Long exists = roleMapper.selectCount(new LambdaQueryWrapper<SysRole>().eq(SysRole::getRoleCode, code));
        if (exists != null && exists > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "角色编码已存在: " + code);
        }
        LocalDateTime now = LocalDateTime.now();
        SysRole role = new SysRole();
        role.setRoleName(req.getRoleName().trim());
        role.setRoleCode(code);
        role.setDataScope(StringUtils.hasText(req.getDataScope()) ? req.getDataScope().trim().toUpperCase() : "DEPT");
        role.setSortOrder(req.getSortOrder() != null ? req.getSortOrder() : 10);
        role.setEnabled(req.getEnabled() != null ? req.getEnabled() : Boolean.TRUE);
        role.setIsSystem(false);
        role.setRemark(req.getRemark());
        role.setCreatedAt(now);
        role.setUpdatedAt(now);
        roleMapper.insert(role);
        return role;
    }

    @Transactional(rollbackFor = Exception.class)
    public SysRole updateRole(Long id, RoleRequest req, LoginUser operator) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "角色不存在");
        }
        if ("ADMIN".equalsIgnoreCase(role.getRoleCode()) && Boolean.FALSE.equals(req.getEnabled())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能禁用超级管理员角色");
        }
        if (!Boolean.TRUE.equals(role.getIsSystem()) && StringUtils.hasText(req.getRoleCode())) {
            String code = req.getRoleCode().trim().toUpperCase();
            if (!code.equals(role.getRoleCode())) {
                Long exists = roleMapper.selectCount(new LambdaQueryWrapper<SysRole>()
                        .eq(SysRole::getRoleCode, code)
                        .ne(SysRole::getId, id));
                if (exists != null && exists > 0) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "角色编码已存在: " + code);
                }
                role.setRoleCode(code);
            }
        }
        role.setRoleName(req.getRoleName().trim());
        if (StringUtils.hasText(req.getDataScope())) {
            role.setDataScope(req.getDataScope().trim().toUpperCase());
        }
        if (req.getSortOrder() != null) {
            role.setSortOrder(req.getSortOrder());
        }
        if (req.getEnabled() != null) {
            role.setEnabled(req.getEnabled());
        }
        if (req.getRemark() != null) {
            role.setRemark(req.getRemark());
        }
        role.setUpdatedAt(LocalDateTime.now());
        roleMapper.updateById(role);
        onlineSessionService.evictRolePermCache();
        return role;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteRole(Long id, LoginUser operator) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "角色不存在");
        }
        if (Boolean.TRUE.equals(role.getIsSystem())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "系统内置角色不允许删除");
        }
        Long usedCount = userMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRoleCode, role.getRoleCode()));
        if (usedCount != null && usedCount > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "仍有用户绑定该角色，无法删除");
        }
        roleMenuMapper.delete(new LambdaQueryWrapper<SysRoleMenu>().eq(SysRoleMenu::getRoleId, id));
        roleMapper.deleteById(id);
        onlineSessionService.evictRolePermCache();
    }

    public List<Long> getRoleMenuIds(Long roleId) {
        if (roleMapper.selectById(roleId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "角色不存在");
        }
        return roleMenuMapper.selectList(new LambdaQueryWrapper<SysRoleMenu>()
                        .eq(SysRoleMenu::getRoleId, roleId))
                .stream()
                .map(SysRoleMenu::getMenuId)
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public void assignRoleMenus(Long roleId, RoleMenuAssignRequest req, LoginUser operator) {
        SysRole role = roleMapper.selectById(roleId);
        if (role == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "角色不存在");
        }
        roleMenuMapper.delete(new LambdaQueryWrapper<SysRoleMenu>().eq(SysRoleMenu::getRoleId, roleId));
        if (req != null && req.getMenuIds() != null && !req.getMenuIds().isEmpty()) {
            Set<Long> uniqueIds = new LinkedHashSet<>(req.getMenuIds());
            for (Long menuId : uniqueIds) {
                if (menuId != null) {
                    roleMenuMapper.insert(new SysRoleMenu(roleId, menuId));
                }
            }
        }
        if (req != null && StringUtils.hasText(req.getDataScope())) {
            role.setDataScope(req.getDataScope().trim().toUpperCase());
            role.setUpdatedAt(LocalDateTime.now());
            roleMapper.updateById(role);
        }
        onlineSessionService.evictRolePermCache();
    }

    public List<MenuTreeVO> getMenuTree() {
        List<SysMenu> all = menuMapper.selectList(new LambdaQueryWrapper<SysMenu>()
                .orderByAsc(SysMenu::getSortOrder, SysMenu::getId));
        return AuthService.buildMenuTree(all, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public SysMenu createMenu(MenuRequest req, LoginUser operator) {
        LocalDateTime now = LocalDateTime.now();
        SysMenu menu = new SysMenu();
        menu.setParentId(req.getParentId() != null ? req.getParentId() : 0L);
        menu.setMenuName(req.getMenuName().trim());
        menu.setMenuType(StringUtils.hasText(req.getMenuType()) ? req.getMenuType().trim().toUpperCase() : "C");
        menu.setPath(req.getPath());
        menu.setComponent(req.getComponent());
        menu.setPerms(req.getPerms());
        menu.setIcon(req.getIcon());
        menu.setSortOrder(req.getSortOrder() != null ? req.getSortOrder() : 0);
        menu.setVisible(req.getVisible() != null ? req.getVisible() : Boolean.TRUE);
        menu.setEnabled(req.getEnabled() != null ? req.getEnabled() : Boolean.TRUE);
        menu.setCreatedAt(now);
        menu.setUpdatedAt(now);
        menuMapper.insert(menu);
        onlineSessionService.evictRolePermCache();
        return menu;
    }

    @Transactional(rollbackFor = Exception.class)
    public SysMenu updateMenu(Long id, MenuRequest req, LoginUser operator) {
        SysMenu menu = menuMapper.selectById(id);
        if (menu == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "菜单不存在");
        }
        if (req.getParentId() != null) {
            if (id.equals(req.getParentId())) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "上级菜单不能为自身");
            }
            menu.setParentId(req.getParentId());
        }
        menu.setMenuName(req.getMenuName().trim());
        if (StringUtils.hasText(req.getMenuType())) {
            menu.setMenuType(req.getMenuType().trim().toUpperCase());
        }
        menu.setPath(req.getPath());
        menu.setComponent(req.getComponent());
        menu.setPerms(req.getPerms());
        menu.setIcon(req.getIcon());
        if (req.getSortOrder() != null) {
            menu.setSortOrder(req.getSortOrder());
        }
        if (req.getVisible() != null) {
            menu.setVisible(req.getVisible());
        }
        if (req.getEnabled() != null) {
            menu.setEnabled(req.getEnabled());
        }
        menu.setUpdatedAt(LocalDateTime.now());
        menuMapper.updateById(menu);
        onlineSessionService.evictRolePermCache();
        return menu;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteMenu(Long id, LoginUser operator) {
        SysMenu menu = menuMapper.selectById(id);
        if (menu == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "菜单不存在");
        }
        Long childCount = menuMapper.selectCount(new LambdaQueryWrapper<SysMenu>().eq(SysMenu::getParentId, id));
        if (childCount != null && childCount > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "存在子菜单或按钮，无法删除");
        }
        roleMenuMapper.delete(new LambdaQueryWrapper<SysRoleMenu>().eq(SysRoleMenu::getMenuId, id));
        menuMapper.deleteById(id);
        onlineSessionService.evictRolePermCache();
    }

    public List<SysDictType> listDictTypes(String keyword) {
        LambdaQueryWrapper<SysDictType> wrapper = new LambdaQueryWrapper<SysDictType>()
                .orderByAsc(SysDictType::getId);
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(SysDictType::getDictName, kw).or().like(SysDictType::getDictType, kw));
        }
        return dictTypeMapper.selectList(wrapper);
    }

    @Transactional(rollbackFor = Exception.class)
    public SysDictType createDictType(DictTypeRequest req, LoginUser operator) {
        String type = req.getDictType().trim();
        Long exists = dictTypeMapper.selectCount(new LambdaQueryWrapper<SysDictType>().eq(SysDictType::getDictType, type));
        if (exists != null && exists > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "字典类型编码已存在: " + type);
        }
        LocalDateTime now = LocalDateTime.now();
        SysDictType entity = new SysDictType();
        entity.setDictName(req.getDictName().trim());
        entity.setDictType(type);
        entity.setEnabled(req.getEnabled() != null ? req.getEnabled() : Boolean.TRUE);
        entity.setRemark(req.getRemark());
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        dictTypeMapper.insert(entity);
        return entity;
    }

    @Transactional(rollbackFor = Exception.class)
    public SysDictType updateDictType(Long id, DictTypeRequest req, LoginUser operator) {
        SysDictType existing = dictTypeMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "字典类型不存在");
        }
        String oldType = existing.getDictType();
        String nextType = req.getDictType().trim();
        if (!oldType.equals(nextType)) {
            Long dup = dictTypeMapper.selectCount(new LambdaQueryWrapper<SysDictType>()
                    .eq(SysDictType::getDictType, nextType)
                    .ne(SysDictType::getId, id));
            if (dup != null && dup > 0) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "字典类型编码已存在: " + nextType);
            }
            dictDataMapper.update(null, new LambdaUpdateWrapper<SysDictData>()
                    .eq(SysDictData::getDictType, oldType)
                    .set(SysDictData::getDictType, nextType));
            existing.setDictType(nextType);
        }
        existing.setDictName(req.getDictName().trim());
        if (req.getEnabled() != null) {
            existing.setEnabled(req.getEnabled());
        }
        existing.setRemark(req.getRemark());
        existing.setUpdatedAt(LocalDateTime.now());
        dictTypeMapper.updateById(existing);
        evictDictCache();
        return existing;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDictType(Long id, LoginUser operator) {
        SysDictType existing = dictTypeMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "字典类型不存在");
        }
        dictDataMapper.delete(new LambdaQueryWrapper<SysDictData>().eq(SysDictData::getDictType, existing.getDictType()));
        dictTypeMapper.deleteById(id);
        evictDictCache();
    }

    @Cacheable(value = DICT_CACHE, key = "#dictType")
    public List<SysDictData> listDictData(String dictType) {
        return dictDataMapper.selectList(new LambdaQueryWrapper<SysDictData>()
                .eq(SysDictData::getDictType, dictType)
                .orderByAsc(SysDictData::getSortOrder, SysDictData::getId));
    }

    public List<SysDictData> listEnabledDictData(String dictType) {
        return dictDataMapper.selectList(new LambdaQueryWrapper<SysDictData>()
                .eq(SysDictData::getDictType, dictType)
                .eq(SysDictData::getEnabled, true)
                .orderByAsc(SysDictData::getSortOrder, SysDictData::getId));
    }

    @Transactional(rollbackFor = Exception.class)
    public SysDictData createDictData(DictDataRequest req, LoginUser operator) {
        if (!StringUtils.hasText(req.getDictType())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "字典类型不能为空");
        }
        String dictType = req.getDictType().trim();
        Long typeExists = dictTypeMapper.selectCount(new LambdaQueryWrapper<SysDictType>()
                .eq(SysDictType::getDictType, dictType));
        if (typeExists == null || typeExists == 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "字典类型不存在: " + dictType);
        }
        SysDictData data = new SysDictData();
        data.setDictType(dictType);
        data.setDictLabel(req.getDictLabel().trim());
        data.setDictValue(req.getDictValue().trim());
        data.setTagTheme(StringUtils.hasText(req.getTagTheme()) ? req.getTagTheme().trim() : "default");
        data.setSortOrder(req.getSortOrder() != null ? req.getSortOrder() : 0);
        data.setEnabled(req.getEnabled() != null ? req.getEnabled() : Boolean.TRUE);
        data.setIsDefault(req.getIsDefault() != null ? req.getIsDefault() : Boolean.FALSE);
        data.setRemark(req.getRemark());
        data.setCreatedAt(LocalDateTime.now());
        dictDataMapper.insert(data);
        evictDictCache();
        return data;
    }

    @Transactional(rollbackFor = Exception.class)
    public SysDictData updateDictData(Long id, DictDataRequest req, LoginUser operator) {
        SysDictData existing = dictDataMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "字典数据项不存在");
        }
        existing.setDictLabel(req.getDictLabel().trim());
        existing.setDictValue(req.getDictValue().trim());
        if (StringUtils.hasText(req.getTagTheme())) {
            existing.setTagTheme(req.getTagTheme().trim());
        }
        if (req.getSortOrder() != null) {
            existing.setSortOrder(req.getSortOrder());
        }
        if (req.getEnabled() != null) {
            existing.setEnabled(req.getEnabled());
        }
        if (req.getIsDefault() != null) {
            existing.setIsDefault(req.getIsDefault());
        }
        existing.setRemark(req.getRemark());
        dictDataMapper.updateById(existing);
        evictDictCache();
        return existing;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDictData(Long id, LoginUser operator) {
        SysDictData existing = dictDataMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "字典数据项不存在");
        }
        dictDataMapper.deleteById(id);
        evictDictCache();
    }

    private void validatePasswordComplexity(String password) {
        if (!"true".equalsIgnoreCase(configService.getString("security.password_require_complex", "false"))) {
            return;
        }
        boolean hasLetter = password != null && password.matches(".*[A-Za-z].*");
        boolean hasDigit = password != null && password.matches(".*\\d.*");
        if (password == null || password.length() < 8 || !hasLetter || !hasDigit) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "密码须不少于8位且同时包含字母和数字");
        }
    }

    private void evictDictCache() {
        Cache cache = cacheManager.getCache(DICT_CACHE);
        if (cache != null) {
            cache.clear();
        }
    }

    private UserVO toUserVO(SysUser user, String deptName) {
        boolean locked = user.getLockedUntil() != null && user.getLockedUntil().isAfter(LocalDateTime.now());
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
                .loginFailCount(user.getLoginFailCount() != null ? user.getLoginFailCount() : 0)
                .lockedUntil(user.getLockedUntil())
                .locked(locked)
                .lastLoginAt(user.getLastLoginAt())
                .lastLoginIp(user.getLastLoginIp())
                .createdAt(user.getCreatedAt())
                .build();
    }
}
