package com.quanxiaoha.xiaohashu.gateway.auth;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.AntPathMatcher;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

class GuestBrowsePathsTest {
    private boolean isPublic(String path) {
        String[] paths = (String[]) ReflectionTestUtils.getField(SaTokenConfigure.class, "PUBLIC_PATHS");
        return Arrays.stream(paths).anyMatch(pattern -> new AntPathMatcher().match(pattern, path));
    }

    @Test
    void allowsReadEndpointsButKeepsWritesAndPersonalInteractionsProtected() {
        for (String path : new String[]{"/note/channel/list", "/note/discover/note/list",
                "/note/profile/note/list", "/note/note/detail", "/user/user/profile",
                "/relation/relation/count", "/count/user/batch"}) {
            assertTrue(isPublic(path), path);
        }
        for (String path : new String[]{"/note/note/publish", "/note/note/update", "/note/note/delete",
                "/note/note/visible/onlyme", "/note/note/like", "/note/note/unlike",
                "/note/note/collect", "/note/note/uncollect", "/note/note/like/list",
                "/note/note/collect/list", "/relation/relation/follow", "/relation/relation/unfollow",
                "/user/user/update", "/relation/relation/status",
                "/oss/file/upload", "/count/internal/count/changes/batch"}) {
            assertFalse(isPublic(path), path);
        }
    }
}
