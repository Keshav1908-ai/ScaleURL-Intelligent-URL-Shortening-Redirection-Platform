package com.scaleurl.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.scaleurl.config.AppProperties;
import com.scaleurl.dto.request.CreateUrlRequest;
import com.scaleurl.dto.request.UpdateUrlRequest;
import com.scaleurl.dto.response.BulkDeleteResponse;
import com.scaleurl.dto.response.PageResponse;
import com.scaleurl.dto.response.UrlResponse;
import com.scaleurl.entity.LinkStatus;
import com.scaleurl.entity.Url;
import com.scaleurl.exception.AliasUnavailableException;
import com.scaleurl.exception.ApiException;
import com.scaleurl.exception.ErrorCode;
import com.scaleurl.exception.ResourceNotFoundException;
import com.scaleurl.repository.UrlJdbcRepository;
import com.scaleurl.repository.UrlJdbcRepository.NewUrl;
import com.scaleurl.repository.UrlRepository;
import com.scaleurl.repository.UserPreferencesRepository;
import com.scaleurl.security.AuthUser;
import com.scaleurl.util.UrlValidator;
import com.scaleurl.util.Uuids;

import jakarta.persistence.criteria.Predicate;

/**
 * Link lifecycle: create, read, update, enable/disable, delete.
 *
 * <p>Ownership: a user can only see and change their own links. Requests for
 * someone else's link get 404 (not 403) so link ids cannot be probed.
 */
@Service
public class UrlService {

    private static final Logger log = LoggerFactory.getLogger(UrlService.class);
    private static final int MAX_PAGE_SIZE = 100;

    private final UrlRepository urlRepository;
    private final UrlJdbcRepository urlJdbcRepository;
    private final UserPreferencesRepository preferencesRepository;
    private final UrlValidator urlValidator;
    private final AliasService aliasService;
    private final ShortCodeGenerator codeGenerator;
    private final ExpirationPolicy expirationPolicy;
    private final CacheService cacheService;
    private final LinkMapper mapper;
    private final AppProperties properties;
    private final Clock clock;

    public UrlService(UrlRepository urlRepository, UrlJdbcRepository urlJdbcRepository,
                      UserPreferencesRepository preferencesRepository, UrlValidator urlValidator,
                      AliasService aliasService, ShortCodeGenerator codeGenerator, ExpirationPolicy expirationPolicy,
                      CacheService cacheService, LinkMapper mapper, AppProperties properties, Clock clock) {
        this.urlRepository = urlRepository;
        this.urlJdbcRepository = urlJdbcRepository;
        this.preferencesRepository = preferencesRepository;
        this.urlValidator = urlValidator;
        this.aliasService = aliasService;
        this.codeGenerator = codeGenerator;
        this.expirationPolicy = expirationPolicy;
        this.cacheService = cacheService;
        this.mapper = mapper;
        this.properties = properties;
        this.clock = clock;
    }

    // ----------------------------------------------------------------- create

    /**
     * Creates a link for {@code owner}, or a guest link when {@code owner} is null.
     *
     * <p>Concurrency: the identifier is claimed with a single
     * {@code INSERT ... ON CONFLICT DO NOTHING}. If two requests race for the
     * same alias, PostgreSQL lets exactly one insert succeed; the other sees
     * zero affected rows and gets 409. No check-then-insert window exists.
     */
    @Transactional
    public UrlResponse create(CreateUrlRequest request, AuthUser owner) {
        boolean guest = owner == null;
        if (guest && !properties.guest().enabled()) {
            throw new ApiException(ErrorCode.GUEST_SHORTENING_DISABLED, "Sign in to create short links");
        }
        String originalUrl = urlValidator.validateAndNormalize(request.originalUrl());
        Instant expiresAt = expirationPolicy.forCreate(request.expiresAt(), guest);
        String title = guest ? null : normalizeTitle(request.title());
        UUID ownerId = guest ? null : owner.id();
        UUID id = Uuids.v7();
        Instant now = clock.instant();

        String shortCode;
        boolean hasAlias = request.customAlias() != null && !request.customAlias().isBlank();
        if (hasAlias) {
            shortCode = aliasService.normalizeAndValidate(request.customAlias());
            if (!urlJdbcRepository.insertIfAbsent(new NewUrl(id, ownerId, originalUrl, shortCode, shortCode, title,
                    expiresAt, now))) {
                throw new AliasUnavailableException(shortCode);
            }
        } else {
            shortCode = insertWithGeneratedCode(id, ownerId, originalUrl, title, expiresAt, now, codeLength(ownerId));
        }

        Url url = urlRepository.findById(id).orElseThrow();
        cacheService.putAfterCommit(url);
        log.info("Link created id={} code={} owner={} customAlias={}", id, shortCode,
                guest ? "guest" : ownerId, hasAlias);
        return mapper.toResponse(url);
    }

    private String insertWithGeneratedCode(UUID id, UUID ownerId, String originalUrl, String title,
                                           Instant expiresAt, Instant now, int length) {
        int attempts = properties.shortCode().maxAttempts();
        for (int attempt = 0; attempt < attempts; attempt++) {
            // After repeated collisions (only plausible in a nearly full code space) grow the code by one.
            int effectiveLength = Math.min(properties.shortCode().maxLength(), attempt < attempts / 2 ? length : length + 1);
            String code = codeGenerator.generate(effectiveLength);
            if (aliasService.isReserved(code)) {
                continue;
            }
            if (urlJdbcRepository.insertIfAbsent(new NewUrl(id, ownerId, originalUrl, code, null, title, expiresAt, now))) {
                if (attempt > 0) {
                    log.debug("Short code collision resolved after {} retries", attempt);
                }
                return code;
            }
        }
        log.error("Could not allocate a unique short code after {} attempts", attempts);
        throw new ApiException(ErrorCode.SHORT_CODE_SPACE_EXHAUSTED,
                "Could not allocate a short code right now. Please try again.");
    }

    private int codeLength(UUID ownerId) {
        int length = properties.shortCode().defaultLength();
        if (ownerId != null) {
            length = preferencesRepository.findById(ownerId).map(p -> (int) p.getShortCodeLength()).orElse(length);
        }
        return Math.max(properties.shortCode().minLength(), Math.min(properties.shortCode().maxLength(), length));
    }

    // ------------------------------------------------------------------- read

    @Transactional(readOnly = true)
    public UrlResponse get(UUID id, AuthUser user) {
        return mapper.toResponse(findOwned(id, user));
    }

    @Transactional(readOnly = true)
    public PageResponse<UrlResponse> list(UUID ownerId, String search, LinkStatus status, String sort,
                                          String direction, int page, int size) {
        Page<Url> result = urlRepository.findAll(
                filter(ownerId, search, status, clock.instant()),
                PageRequest.of(Math.max(0, page), Math.min(MAX_PAGE_SIZE, Math.max(1, size)), sort(sort, direction)));
        return PageResponse.of(result, mapper::toResponse);
    }

    /**
     * Builds the listing filter. {@code ownerId == null} lists all links (admin).
     * Search matches destination, code/alias and title, case-insensitively.
     */
    static Specification<Url> filter(UUID ownerId, String search, LinkStatus status, Instant now) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (ownerId != null) {
                predicates.add(cb.equal(root.get("userId"), ownerId));
            }
            if (search != null && !search.isBlank()) {
                String pattern = "%" + escapeLike(search.strip().toLowerCase(Locale.ROOT)) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("originalUrl")), pattern, '\\'),
                        cb.like(cb.lower(root.get("shortCode")), pattern, '\\'),
                        cb.like(cb.lower(root.get("title")), pattern, '\\')));
            }
            if (status != null) {
                switch (status) {
                    case ACTIVE -> predicates.add(cb.and(cb.isTrue(root.get("active")),
                            cb.or(cb.isNull(root.get("expiresAt")), cb.greaterThan(root.get("expiresAt"), now))));
                    case EXPIRED -> predicates.add(cb.and(cb.isTrue(root.get("active")),
                            cb.lessThanOrEqualTo(root.get("expiresAt"), now)));
                    case DISABLED -> predicates.add(cb.isFalse(root.get("active")));
                }
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static Sort sort(String field, String direction) {
        String property = switch (field == null ? "" : field) {
            case "clicks", "clickCount" -> "clickCount";
            case "expiresAt" -> "expiresAt";
            case "title" -> "title";
            case "lastClickedAt" -> "lastClickedAt";
            default -> "createdAt";
        };
        Sort.Direction dir = "asc".equalsIgnoreCase(direction) ? Sort.Direction.ASC : Sort.Direction.DESC;
        // Secondary key keeps pagination stable when the primary key ties.
        return Sort.by(new Sort.Order(dir, property), Sort.Order.desc("id"));
    }

    // ----------------------------------------------------------------- update

    @Transactional
    public UrlResponse update(UUID id, UpdateUrlRequest request, AuthUser user) {
        Url url = findOwned(id, user);
        url.setOriginalUrl(urlValidator.validateAndNormalize(request.originalUrl()));
        url.setTitle(normalizeTitle(request.title()));
        url.setExpiresAt(expirationPolicy.forUpdate(request.expiresAt(), url.getExpiresAt()));
        // Flush now so the optimistic-lock version is incremented (or a concurrent
        // modification detected) before the cache is told about the new version.
        Url saved = urlRepository.saveAndFlush(url);
        cacheService.refreshAfterCommit(saved);
        log.info("Link updated id={} code={}", saved.getId(), saved.getShortCode());
        return mapper.toResponse(saved);
    }

    @Transactional
    public UrlResponse setActive(UUID id, boolean active, AuthUser user) {
        return applyStatus(findOwned(id, user), active);
    }

    @Transactional
    public UrlResponse adminSetActive(UUID id, boolean active) {
        return applyStatus(urlRepository.findById(id).orElseThrow(UrlService::notFound), active);
    }

    private UrlResponse applyStatus(Url url, boolean active) {
        url.setActive(active);
        Url saved = urlRepository.saveAndFlush(url);
        cacheService.refreshAfterCommit(saved);
        log.info("Link {} id={} code={}", active ? "enabled" : "disabled", saved.getId(), saved.getShortCode());
        return mapper.toResponse(saved);
    }

    // ----------------------------------------------------------------- delete

    @Transactional
    public void delete(UUID id, AuthUser user) {
        remove(findOwned(id, user));
    }

    @Transactional
    public void adminDelete(UUID id) {
        remove(urlRepository.findById(id).orElseThrow(UrlService::notFound));
    }

    @Transactional
    public BulkDeleteResponse bulkDelete(List<UUID> ids, AuthUser user) {
        List<UUID> distinct = ids.stream().distinct().toList();
        List<Url> owned = urlRepository.findAllByIdInAndUserId(distinct, user.id());
        owned.forEach(this::remove);
        return new BulkDeleteResponse(distinct.size(), owned.size());
    }

    private void remove(Url url) {
        urlRepository.delete(url);
        urlRepository.flush();
        cacheService.tombstoneAfterCommit(url.getShortCode(), url.getVersion());
        log.info("Link deleted id={} code={}", url.getId(), url.getShortCode());
    }

    // ---------------------------------------------------------------- helpers

    private Url findOwned(UUID id, AuthUser user) {
        return urlRepository.findByIdAndUserId(id, user.id()).orElseThrow(UrlService::notFound);
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException(ErrorCode.LINK_NOT_FOUND, "Link not found");
    }

    private static String normalizeTitle(String title) {
        if (title == null) {
            return null;
        }
        String stripped = title.strip();
        return stripped.isEmpty() ? null : stripped;
    }
}
