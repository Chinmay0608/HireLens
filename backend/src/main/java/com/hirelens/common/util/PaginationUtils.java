package com.hirelens.common.util;

import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

public final class PaginationUtils {

    public static final int DEFAULT_PAGE = 0;
    public static final int DEFAULT_SIZE = 20;
    public static final int MIN_SIZE = 1;
    public static final int MAX_SIZE = 50;
    public static final int MAX_PAGE = 10_000;

    private PaginationUtils() {
    }

    public static Pageable resolveCreatedAtDescPage(int page, int size) {
        if (page < 0) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Query parameter 'page' must be greater than or equal to 0.");
        }
        if (page > MAX_PAGE) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Query parameter 'page' must not exceed " + MAX_PAGE + ".");
        }
        int clampedSize = clampSize(size);
        return PageRequest.of(page, clampedSize, Sort.by(Sort.Direction.DESC, "createdAt"));
    }

    public static int clampSize(int size) {
        if (size < MIN_SIZE) {
            return MIN_SIZE;
        }
        return Math.min(size, MAX_SIZE);
    }

    public static boolean hasMore(int page, int size, long totalCount) {
        if (page < 0 || size <= 0 || totalCount <= 0) {
            return false;
        }
        return ((long) page + 1L) * (long) size < totalCount;
    }
}
