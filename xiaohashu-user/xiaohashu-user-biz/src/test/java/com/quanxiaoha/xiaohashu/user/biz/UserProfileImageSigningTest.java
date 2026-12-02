package com.quanxiaoha.xiaohashu.user.biz;

import com.quanxiaoha.xiaohashu.user.biz.controller.UserProfileController;
import com.quanxiaoha.xiaohashu.user.biz.domain.dataobject.UserDO;
import com.quanxiaoha.xiaohashu.user.biz.domain.mapper.UserDOMapper;
import com.quanxiaoha.xiaohashu.oss.api.FileReadFeignApi;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserProfileImageSigningTest {
    @Test void signsUploadedAvatarWithoutChangingStoredValueAndKeepsEmptyAvatarEmpty() {
        var controller = new UserProfileController();
        var users = mock(UserDOMapper.class);
        var signer = mock(FileReadFeignApi.class);
        ReflectionTestUtils.setField(controller, "userDOMapper", users);
        ReflectionTestUtils.setField(controller, "fileReadFeignApi", signer);
        var user = new UserDO();
        user.setId(100L);
        user.setAvatar("https://private-bucket/avatar.png");
        when(users.selectByPrimaryKey(100L)).thenReturn(user);
        when(signer.sign(Arrays.asList(user.getAvatar(), null)))
                .thenReturn(Arrays.asList(user.getAvatar()+"?signed=1", null));
        var data = controller.profile(new UserProfileController.ProfileRequest(100L)).getData();
        assertEquals("https://private-bucket/avatar.png?signed=1", data.avatar());
        assertEquals("https://private-bucket/avatar.png", user.getAvatar());
        user.setAvatar(null);
        assertNull(controller.profile(new UserProfileController.ProfileRequest(100L)).getData().avatar());
        verify(signer, times(1)).sign(anyList());
        verify(users, never()).updateByPrimaryKeySelective(any());
    }
}
