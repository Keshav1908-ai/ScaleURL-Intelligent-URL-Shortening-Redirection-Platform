package com.scaleurl.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.scaleurl.entity.UserPreferences;

public interface UserPreferencesRepository extends JpaRepository<UserPreferences, UUID> {
}
