import axios from '@/axios'
import { getRelationCount, getFollowingStatus } from '@/api/relation'
import { useUserStore } from '@/stores/user'

// 接口前缀
const API_PREFIX = '/user/user'

/**
 * 获取用户个人资料
 */
export async function getUserProfile(userId) {
  const res = await axios.post(`${API_PREFIX}/profile`, { userId: userId === 'undefined' ? null : userId })
  if (!res.success || !res.data) return res
  const userStore = useUserStore()
  const viewerId = userStore.token ? userStore.profile.userId : null
  const [count, status, received] = await Promise.all([
    getRelationCount(res.data.userId).catch(() => null),
    viewerId && String(viewerId) !== String(res.data.userId)
      ? getFollowingStatus(viewerId, res.data.userId).catch(() => null)
      : Promise.resolve(null),
    axios.post('/count/user/batch', {userIds: [res.data.userId]}, {silent: true}).catch(() => null),
  ])
  const receivedCounts = received?.success
    ? received.data?.find(item => String(item.userId) === String(res.data.userId)) : null
  const receivedAvailable = receivedCounts?.likesReceivedTotal != null && receivedCounts?.collectsReceivedTotal != null
  return {...res, data: {...res.data,
    likeAndCollectTotal: receivedAvailable
      ? Number(receivedCounts.likesReceivedTotal) + Number(receivedCounts.collectsReceivedTotal) : null,
    receivedCountsAvailable: receivedAvailable,
    followingTotal: count?.success ? count.data.followingTotal : null,
    fansTotal: count?.success ? count.data.fansTotal : null,
    following: status?.success ? status.data.following : false,
    followingAvailable: !!status?.success,
  }}
}

/**
 * 更新用户资料
 */
export function updateUserProfile(data) {
  // 创建 FormData 对象用于文件上传
  const formData = new FormData()
  
  // 如果有头像文件，添加到表单
  if (data.avatar && data.avatar instanceof File) {
    formData.append('avatar', data.avatar)
  }
  
  // 添加其他字段
  if (data.nickname) formData.append('nickname', data.nickname)
  if (data.xiaohashuId) formData.append('xiaohashuId', data.xiaohashuId)
  if (data.sex !== undefined && data.sex !== null) formData.append('sex', data.sex)
  if (data.birthday) formData.append('birthday', data.birthday)
  if (data.introduction !== undefined && data.introduction !== null) formData.append('introduction', data.introduction)
  
  return axios.post(`${API_PREFIX}/update`, formData, {
    headers: {
      'Content-Type': 'multipart/form-data'
    }
  })
}


