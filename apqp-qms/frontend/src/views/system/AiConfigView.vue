<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  aiConfigApi,
  type AiConfigTestResult,
  type AiConfigView as AiConfigData,
  type AiProvider,
} from '@/api/system'

/**
 * 系统管理 → AI 配置。
 *
 * 只对系统管理员开放；密钥保存到本机数据库，接口只返回掩码。
 * 保存后直接更新运行时配置，不需要重启；测试按钮使用已保存配置发一个最小请求。
 */
const loading = ref(false)
const saving = ref(false)
const testing = ref(false)
const view = ref<AiConfigData | null>(null)
const testResult = ref<AiConfigTestResult | null>(null)

const configForm = ref({
  provider: 'OPENAI_COMPATIBLE' as AiProvider,
  enabled: false,
  baseUrl: 'https://api.deepseek.com',
  modelName: 'deepseek-flash',
  apiKey: '',
  clearApiKey: false,
  ollamaApiKey: '',
  clearOllamaApiKey: false,
  timeoutSeconds: 180,
  maxTokens: 40000,
})
const lastProvider = ref<AiProvider>('OPENAI_COMPATIBLE')

const isOllama = computed(() => configForm.value.provider === 'OLLAMA')
const savedReady = computed(() => Boolean(view.value?.enabled
  && (view.value.provider === 'OLLAMA' || view.value.apiKeyConfigured)))
const canTest = computed(() => savedReady.value)

function defaultBaseUrl(provider: AiProvider) {
  return provider === 'OLLAMA' ? 'http://localhost:11434/v1' : 'https://api.deepseek.com'
}

function onProviderChange(provider: AiProvider) {
  // 只在仍是旧 Provider 的默认地址时帮忙换默认值；绝不覆盖手工填写的自定义地址。
  if (configForm.value.baseUrl.trim() === defaultBaseUrl(lastProvider.value)) {
    configForm.value.baseUrl = defaultBaseUrl(provider)
  }
  lastProvider.value = provider
}

async function load() {
  loading.value = true
  try {
    view.value = await aiConfigApi.get()
    Object.assign(configForm.value, {
      provider: view.value.provider,
      enabled: view.value.enabled,
      baseUrl: view.value.baseUrl,
      modelName: view.value.model,
      apiKey: '',
      clearApiKey: false,
      ollamaApiKey: '',
      clearOllamaApiKey: false,
      timeoutSeconds: view.value.timeoutSeconds,
      maxTokens: view.value.maxTokens,
    })
    lastProvider.value = view.value.provider
    testResult.value = null
  } finally {
    loading.value = false
  }
}

async function save() {
  if (!configForm.value.baseUrl.trim() || !configForm.value.modelName.trim()) {
    ElMessage.warning('API 地址和模型名称必填')
    return
  }
  saving.value = true
  try {
    view.value = await aiConfigApi.save({
      provider: configForm.value.provider,
      enabled: configForm.value.enabled,
      baseUrl: configForm.value.baseUrl.trim(),
      model: configForm.value.modelName.trim(),
      apiKey: !isOllama.value && !configForm.value.clearApiKey
        ? (configForm.value.apiKey.trim() || undefined) : undefined,
      clearApiKey: !isOllama.value && configForm.value.clearApiKey,
      ollamaApiKey: isOllama.value && !configForm.value.clearOllamaApiKey
        ? (configForm.value.ollamaApiKey.trim() || undefined) : undefined,
      clearOllamaApiKey: isOllama.value && configForm.value.clearOllamaApiKey,
      timeoutSeconds: configForm.value.timeoutSeconds,
      maxTokens: configForm.value.maxTokens,
    })
    configForm.value.apiKey = ''
    configForm.value.clearApiKey = false
    configForm.value.ollamaApiKey = ''
    configForm.value.clearOllamaApiKey = false
    lastProvider.value = view.value.provider
    testResult.value = null
    ElMessage.success('AI 配置已保存，立即生效')
    if (view.value.enabled && view.value.provider === 'OPENAI_COMPATIBLE' && !view.value.apiKeyConfigured) {
      ElMessage.warning('云端 Provider 已启用但尚未配置 API Key')
    }
  } finally {
    saving.value = false
  }
}

async function test() {
  if (!canTest.value) {
    ElMessage.warning('请先保存启用状态和有效凭证，再测试连接')
    return
  }
  testing.value = true
  testResult.value = null
  try {
    testResult.value = await aiConfigApi.test()
    if (testResult.value.ok) {
      ElMessage.success(`连接成功（${testResult.value.latencyMs} ms）`)
    } else {
      ElMessage.error('连接失败，请查看下方原因')
    }
  } catch {
    // 请求工具已显示失败原因
  } finally {
    testing.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">AI 配置</h1>
        <p class="page-desc">
          在云端兼容 API 与本机 Ollama 之间切换，配置截图识别和 FMEA 候选失效的模型。仅系统管理员可读写，密钥只显示掩码。
        </p>
      </div>
      <div class="page-actions">
        <el-button :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <el-alert v-if="view?.enabled && (view?.provider === 'OLLAMA' || view?.apiKeyConfigured)"
              type="success" :closable="false" show-icon style="margin-bottom: 16px">
      <template #title>
        {{ view.provider === 'OLLAMA' ? '本地 Ollama 已启用' : '云端兼容 API 已启用' }}
      </template>
      <div>
        当前模型：{{ view?.model }}；服务地址：{{ view?.baseUrl }}。
        <template v-if="view?.provider === 'OLLAMA'">
          Ollama 默认不需要 API Key；图片识别还要求此模型支持视觉输入。
          <template v-if="view?.ollamaApiKeyConfigured">代理 Key：{{ view?.ollamaApiKeyMasked }}。</template>
        </template>
        <template v-else>云端 Key：{{ view?.apiKeyMasked }}。</template>
        配置存在不代表服务一定可达，请用「测试连接」验证文本接口。
      </div>
    </el-alert>
    <el-alert v-else-if="view?.enabled && view?.provider === 'OPENAI_COMPATIBLE'" type="warning"
              :closable="false" show-icon style="margin-bottom: 16px"
              title="云端 Provider 已启用但未配置 API Key；请填写云端密钥，或切换到 Ollama。" />
    <el-alert v-else-if="view?.enabled" type="info" :closable="false" show-icon
              style="margin-bottom: 16px" title="AI 已启用；请确认 Provider 地址和模型名称可从后端主机访问。" />
    <el-alert v-else type="info" :closable="false" show-icon style="margin-bottom: 16px"
              title="AI 当前关闭；保存时打开“启用 AI”后，FMEA 与截图识别按钮才可用。" />

    <div class="card" v-loading="loading">
      <div class="card-head">
        <span class="card-title">AI Provider</span>
        <span class="card-hint">云端兼容服务与本地 Ollama 共用同一套文本/视觉请求；密钥按 Provider 独立保存。</span>
      </div>
      <el-form :model="configForm" label-width="150px" style="max-width: 820px">
        <el-form-item label="启用 AI">
          <el-switch v-model="configForm.enabled" active-text="开启" inactive-text="关闭" />
        </el-form-item>
        <el-form-item label="Provider">
          <el-select v-model="configForm.provider" style="width: 100%" @change="onProviderChange">
            <el-option label="云端 OpenAI 兼容 API" value="OPENAI_COMPATIBLE" />
            <el-option label="本地 Ollama" value="OLLAMA" />
          </el-select>
        </el-form-item>
        <el-form-item label="API 地址" required>
          <el-input v-model="configForm.baseUrl" maxlength="300" show-word-limit
                    :placeholder="isOllama ? 'http://localhost:11434/v1' : 'https://api.deepseek.com'" />
          <div class="card-hint" style="margin-top: 4px">
            系统自动拼接 /chat/completions。{{ isOllama
              ? '该地址由 APQP 后端访问；单机版 localhost 指运行 APQP 的这台电脑。'
              : '可填 DeepSeek、通义千问兼容模式等服务的根地址。' }}
          </div>
        </el-form-item>
        <el-form-item :label="isOllama ? 'Ollama 模型名称' : '云端模型名称'" required>
          <el-input v-model="configForm.modelName" maxlength="100" show-word-limit
                    :placeholder="isOllama ? '填写本机已下载的模型名（可用 ollama list 查看）' : '例如 deepseek-flash'" />
          <div v-if="isOllama" class="card-hint" style="margin-top: 4px">
            图片识别要求该 Ollama 模型支持视觉输入；本页连接测试只验证文本生成。
          </div>
        </el-form-item>
        <el-form-item v-if="!isOllama" label="云端 API Key">
          <el-input v-model="configForm.apiKey" type="password" show-password autocomplete="new-password"
                    maxlength="500" :disabled="configForm.clearApiKey"
                    :placeholder="view?.apiKeyConfigured
                      ? `已保存：${view?.apiKeyMasked}；留空表示不修改`
                      : '输入云端 API Key'" />
          <el-checkbox v-model="configForm.clearApiKey" style="margin-top: 6px">
            清除已保存的云端 Key
          </el-checkbox>
        </el-form-item>
        <el-form-item v-else label="Ollama 代理 Key">
          <el-input v-model="configForm.ollamaApiKey" type="password" show-password autocomplete="new-password"
                    maxlength="500" :disabled="configForm.clearOllamaApiKey"
                    :placeholder="view?.ollamaApiKeyConfigured
                      ? `已保存：${view?.ollamaApiKeyMasked}；留空表示不修改`
                      : '通常留空；仅认证代理需要填写'" />
          <el-checkbox v-model="configForm.clearOllamaApiKey" style="margin-top: 6px">
            清除已保存的 Ollama 代理 Key
          </el-checkbox>
        </el-form-item>
        <el-form-item label="超时时间（秒）">
          <el-input-number v-model="configForm.timeoutSeconds" :min="30" :max="600" controls-position="right" />
        </el-form-item>
        <el-form-item label="最大输出 Token">
          <el-input-number v-model="configForm.maxTokens" :min="1000" :max="128000" :step="1000"
                           controls-position="right" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="saving" @click="save">保存配置</el-button>
          <el-button :loading="testing" :disabled="!canTest" @click="test">测试文本连接</el-button>
          <span class="muted" style="margin-left: 10px">使用已保存的 Provider 与凭证；不验证图片能力</span>
        </el-form-item>
      </el-form>

      <el-alert v-if="testResult" :type="testResult.ok ? 'success' : 'error'" :closable="false" show-icon
                style="margin-top: 8px">
        <template #title>
          {{ testResult.ok ? '连接成功' : '连接失败' }} ·
          {{ testResult.provider === 'OLLAMA' ? 'Ollama' : '云端兼容 API' }} ·
          {{ testResult.model }} · {{ testResult.latencyMs }} ms
        </template>
        <div>{{ testResult.message }}</div>
      </el-alert>

      <div v-if="view?.updatedAt" class="card-hint" style="margin-top: 12px">
        最近更新：{{ view?.updatedAt }}
        <template v-if="view?.updatedBy"> · {{ view.updatedBy }}</template>
      </div>
    </div>

    <div class="card">
      <div class="card-head">
        <span class="card-title">安全与生效说明</span>
      </div>
      <ul class="hint-list">
        <li>只有启用的系统管理员角色可以读取和修改本页；普通 <code>user.manage</code> 账户也会被后端拒绝。</li>
        <li>保存后立即更新运行中的识别服务，无需重启。旧请求不受影响。</li>
        <li>云端 Key 与 Ollama 代理 Key 分开存储、分别掩码；接口不会把某个 Provider 的 Key 发送给另一个 Provider。</li>
        <li>Ollama 默认地址为 <code>http://localhost:11434/v1</code>，APQP 后端必须能访问该地址；若 APQP 运行在 Docker 中，容器里的 localhost 指容器本身，不是宿主机。</li>
        <li>使用 Ollama 图片识别时，模型必须支持视觉输入且已在本机下载；「测试文本连接」不会验证图片识别效果。</li>
        <li>在 Docker 部署时，容器中的 localhost 指容器本身；Docker Desktop 通常需用 <code>http://host.docker.internal:11434/v1</code> 指向宿主机。</li>
        <li>请勿把无认证 Ollama 服务直接暴露到公网；保持 Ollama 只监听本机，或为可达网络配置隔离/认证。</li>
        <li>未保存数据库配置时仍可用 <code>APQP_AI_PROVIDER</code>、<code>APQP_AI_API_KEY</code>、<code>APQP_AI_OLLAMA_API_KEY</code>、<code>APQP_AI_BASE_URL</code>、<code>APQP_AI_MODEL</code> 环境变量兜底。</li>
        <li>FMEA 请求只发送焦点节点及必要上下文；选择云端 Provider 时这些内容会发送到云端服务，选择本机 Ollama 时发送到配置的 Ollama 地址。</li>
        <li>「测试文本连接」会发起一次真实请求；云端可能产生费用，本机 Ollama 会占用本机计算资源。</li>
      </ul>
    </div>
  </div>
</template>

<style scoped>
.hint-list {
  margin: 0;
  padding-left: 20px;
  color: var(--apqp-text-muted);
  font-size: var(--apqp-font-sm);
  line-height: 1.9;
}

.hint-list code {
  padding: 1px 5px;
  border-radius: 4px;
  background: var(--apqp-bg-subtle);
  color: var(--apqp-text);
}
</style>
