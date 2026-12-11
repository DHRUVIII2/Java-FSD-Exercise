package com.example.approval.service;

import com.example.approval.dto.common.PageResponseDto;
import com.example.approval.dto.user.CreateUserRequestDto;
import com.example.approval.dto.user.UpdateUserRequestDto;
import com.example.approval.dto.user.UpdateUserStatusDto;
import com.example.approval.dto.user.UserResponseDto;
import com.example.approval.exception.BadRequestException;
import com.example.approval.exception.ResourceNotFoundException;
import com.example.approval.mapper.DtoMapper;
import com.example.approval.model.User;
import com.example.approval.repository.UserRepository;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class UserService {

    private final UserRepository users;

    public UserService(UserRepository users) {
        this.users = users;
    }

    public UserResponseDto create(CreateUserRequestDto dto) {
        String email = dto.email().trim();
        if (users.existsByEmailIgnoreCase(email)) {
            throw new BadRequestException("Email is already registered");
        }
        Instant now = Instant.now();
        User user = new User();
        user.setName(dto.name().trim());
        user.setEmail(email);
        user.setRole(dto.role());
        user.setActive(true);
        user.setActiveRequestCount(0);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        user.setVersion(0L);
        return DtoMapper.user(users.save(user));
    }

    public PageResponseDto<UserResponseDto> list(int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);

        List<User> all = users.findAll().stream()
                .sorted(Comparator.comparing(User::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        int fromIndex = Math.min(safePage * safeSize, all.size());
        int toIndex = Math.min(fromIndex + safeSize, all.size());
        List<UserResponseDto> content = all.subList(fromIndex, toIndex).stream()
                .map(DtoMapper::user)
                .toList();

        int totalPages = all.isEmpty() ? 0 : (int) Math.ceil((double) all.size() / safeSize);
        boolean last = safePage >= Math.max(totalPages - 1, 0);
        return new PageResponseDto<>(content, safePage, safeSize, all.size(), totalPages, last);
    }

    public UserResponseDto getById(String id) {
        User user = users.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return DtoMapper.user(user);
    }

    public UserResponseDto update(String id, UpdateUserRequestDto dto) {
        User user = users.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        String email = dto.email().trim();
        users.findByEmailIgnoreCase(email)
                .filter(existing -> !existing.getId().equals(id))
                .ifPresent(existing -> {
                    throw new BadRequestException("Email is already registered");
                });

        user.setName(dto.name().trim());
        user.setEmail(email);
        user.setUpdatedAt(Instant.now());
        user.setVersion((user.getVersion() == null ? 0L : user.getVersion()) + 1);
        return DtoMapper.user(users.save(user));
    }

    public UserResponseDto updateStatus(String id, UpdateUserStatusDto dto) {
        User user = users.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        user.setActive(dto.active());
        user.setUpdatedAt(Instant.now());
        user.setVersion((user.getVersion() == null ? 0L : user.getVersion()) + 1);
        return DtoMapper.user(users.save(user));
    }
}
