package com.scaleurl.service;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.scaleurl.config.AppProperties;
import com.scaleurl.dto.response.AliasAvailabilityResponse;
import com.scaleurl.exception.ApiException;
import com.scaleurl.exception.ErrorCode;
import com.scaleurl.repository.UrlRepository;

/**
 * Custom alias rules.
 *
 * <p>Normalization: aliases are trimmed and lower-cased, so "My-Portfolio" and
 * "my-portfolio" are the same alias. Allowed characters: a-z, 0-9, '-' and
 * '_', starting and ending with a letter or digit.
 *
 * <p>{@link #checkAvailability} is advisory (for instant UI feedback). The
 * authoritative check is the unique constraint hit by the actual insert.
 */
@Service
public class AliasService {

    private static final Pattern ALIAS = Pattern.compile("^[a-z0-9](?:[a-z0-9_-]*[a-z0-9])?$");

    private final int minLength;
    private final int maxLength;
    private final Set<String> reserved;
    private final UrlRepository urlRepository;

    public AliasService(AppProperties properties, UrlRepository urlRepository) {
        this.minLength = properties.alias().minLength();
        this.maxLength = properties.alias().maxLength();
        this.reserved = properties.alias().reservedSet();
        this.urlRepository = urlRepository;
    }

    public String normalize(String alias) {
        return alias == null ? null : alias.strip().toLowerCase(Locale.ROOT);
    }

    /** @return the normalized alias. @throws ApiException INVALID_ALIAS with a user-facing reason */
    public String normalizeAndValidate(String alias) {
        String normalized = normalize(alias);
        String problem = validationProblem(normalized);
        if (problem != null) {
            throw new ApiException(ErrorCode.INVALID_ALIAS, problem);
        }
        return normalized;
    }

    public boolean isReserved(String code) {
        return reserved.contains(code.toLowerCase(Locale.ROOT));
    }

    String validationProblem(String normalized) {
        if (normalized == null || normalized.isEmpty()) {
            return "Alias must not be empty";
        }
        if (normalized.length() < minLength || normalized.length() > maxLength) {
            return "Alias must be between " + minLength + " and " + maxLength + " characters";
        }
        if (!ALIAS.matcher(normalized).matches()) {
            return "Alias may contain only letters, numbers, hyphens and underscores, "
                    + "and must start and end with a letter or number";
        }
        if (reserved.contains(normalized)) {
            return "This alias is reserved by the system";
        }
        return null;
    }

    public AliasAvailabilityResponse checkAvailability(String alias) {
        String normalized = normalize(alias);
        String problem = validationProblem(normalized);
        if (problem != null) {
            return new AliasAvailabilityResponse(normalized, false, problem);
        }
        if (urlRepository.existsByShortCode(normalized)) {
            return new AliasAvailabilityResponse(normalized, false, "This alias is already taken");
        }
        return new AliasAvailabilityResponse(normalized, true, null);
    }
}
