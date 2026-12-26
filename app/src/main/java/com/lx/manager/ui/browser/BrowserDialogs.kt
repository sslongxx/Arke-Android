package com.lx.manager.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.lx.manager.R
import com.lx.manager.ui.theme.Arke
import com.lx.manager.ui.theme.ArkeDialog
import com.lx.manager.ui.theme.ArkePrimaryButton
import com.lx.manager.ui.theme.ArkeTextButton

@Composable
internal fun NameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initialName) }
    ArkeDialog(
        onDismissRequest = onDismiss,
        title = title,
        buttons = {
            ArkeTextButton(text = "取消", onClick = onDismiss)
            ArkePrimaryButton(
                text = confirmLabel,
                enabled = text.isNotBlank(),
                onClick = { onConfirm(text) },
            )
        },
    ) {
        androidx.compose.material3.OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            label = { Text("名称") },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun BusyDialog(busy: BusyState, onCancel: () -> Unit) {
    val c = Arke.colors
    Dialog(onDismissRequest = {}) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = c.overlay,
            border = BorderStroke(1.dp, c.line),
            shadowElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 280.dp)
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(busy.title, style = MaterialTheme.typography.titleMedium, color = c.ink)
                if (busy.progress != null) {
                    LinearProgressIndicator(
                        progress = { busy.progress.coerceIn(0f, 1f) },
                        color = c.signal,
                        trackColor = c.wash,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(
                        color = c.signal,
                        trackColor = c.wash,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = busy.detail ?: "请稍候…",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = c.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ArkeTextButton(text = "取消", onClick = onCancel)
            }
        }
    }
}

@Composable
internal fun EmptyState(modifier: Modifier = Modifier) {
    val c = Arke.colors
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(68.dp)
                .clip(CircleShape)
                .background(c.wash),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_arke_folder),
                contentDescription = null,
                tint = c.subtle,
                modifier = Modifier.size(32.dp),
            )
        }
        Text("这个文件夹是空的", style = MaterialTheme.typography.titleSmall, color = c.ink)
        Text(
            text = "点右下角按钮新建文件夹，或长按项目多选后粘贴、移到回收站。",
            style = MaterialTheme.typography.bodySmall,
            color = c.muted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val c = Arke.colors
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_arke_info),
            contentDescription = null,
            tint = c.danger,
            modifier = Modifier.size(36.dp),
        )
        Text("读取失败", style = MaterialTheme.typography.titleSmall, color = c.ink)
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = c.muted,
            textAlign = TextAlign.Center,
        )
        ArkePrimaryButton(text = "重试", onClick = onRetry)
    }
}

@Composable
internal fun AboutDialog(nativeVersion: String, onDismiss: () -> Unit) {
    val c = Arke.colors
    ArkeDialog(
        onDismissRequest = onDismiss,
        title = "关于 AAA奶蛙管理器",
        buttons = {
            ArkePrimaryButton(text = "知道了", onClick = onDismiss)
        },
    ) {
        Column(
            modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("版本 0.18.3（签名方案升级为 v1 + v2 + v3 · 证书不变）", fontWeight = FontWeight.SemiBold, color = c.ink)
            Text(
                text = nativeVersion,
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
            Text(
                "0.18.3：发布包签名方案由仅 v2 升级为 v1（JAR）+ v2 + v3，证书与私钥保持不变（SHA-256 64:D8:28:AB…），0.18.2 及更早的正式签名版本可直接覆盖升级；功能无变化。\n" +
                "0.18.2：修复 0.17.0 改包名后遗留的 JNI 符号失配——Rust 桥接层仍导出旧包名 com.arke.android 的符号，导致全盘索引（「全盘索引暂不可用」）、排序筛选、原生搜索、Markdown / Office 预览、压缩包读写、RAW 与网络位置在 0.17.0 – 0.18.1 里全部抛错并退回兜底。现已把 38 个 JNI 符号同步为 com.lx.manager 并重新编译 arm64-v8a / x86_64 的 libarke_android.so，同时新增护栏单测检查 Kotlin external 方法与 Rust 导出符号一致。\n" +
                "0.18.1：应用更名为「AAA奶蛙管理器」（仓库 LxManager 与包名 com.lx.manager 不变，可直接覆盖升级 0.18.0）；桌面图标换成新的黄色角色图标；文件列表默认使用内置背景图，设置 → 外观 → 背景图仍可更换自定义图片或恢复默认，遮罩浓度整体调低让图片更清晰；说明文档与关于页同步更新。\n" +
                "0.18.0：设置新增深灰主题与自定义背景图（可选图片、更换 / 移除，明显度三档：明显 / 适中 / 柔和，图片复制到应用私有目录）；多选栏与「更多」菜单新增收藏置顶，置顶项始终排在列表最前并带图钉，首页显示「收藏置顶」快捷条；新增跨目录暂存架，可把选中的文件 / 文件夹暂存后到别的文件夹复制或移动过来。\n" +
                "0.17.0：项目更名为「LX管理器」——应用名称、包名（com.lx.manager）与仓库地址统一更新，图标暂保持不变；界面结构与功能沿用 0.16.1，内核署名与 AGPL-3.0 许可保持不变。新包名与旧版不能覆盖安装，请先卸载 0.16.1 及更早版本再安装（数据不会自动迁移）。\n" +
                "0.16.1：真机 UI 测试修复——回收站每次进入都会重新读取（先打开过空回收站、之后删除文件再进来不再显示旧列表）；压缩包超过 20000 条时的截断提示固定在列表上方，不随长列表滚走；设置页的主题模式、强调色、字号 / 密度分段选择、开关与工具栏勾选补充单选 / 勾选 / 开关语义标签，读屏可读。\n" +
                "0.16.0：双栏每栏左上角自带返回键，双栏时顶栏收为 40dp 只留工具栏；顶栏工具栏可在设置里勾选（最多 4 个，默认搜索 / 书签 / 存储位置 / 刷新，「更多」始终保留）；双栏下点击空白、栏头或滑动列表即可激活该栏；多选支持在条目上左滑，从上一个选中项范围多选到此处（列表 / 网格 / 照片视图），长按仍进入选择。\n" +
                "0.15.2：压缩顶部区域——顶栏改为 48dp 紧凑布局（左侧「上一级」箭头、中间名称与路径两行小字），标签条与双栏标题条同步收紧。\n" +
                "0.15.1：修复标签页条被撑满整屏导致看不到文件的问题；并回退部分界面精简——恢复顶栏「回到存储位置 / 刷新」与菜单里的新建标签页、添加书签、双栏模式、关闭标签页、显示隐藏文件，平板默认双栏改为默认关闭。\n" +
                "0.15.0：界面与平板适配——界面字号四档（小 85% / 标准 100% / 大 115% / 特大 130%，只缩放文字）、列表密度三档（紧凑 / 标准 / 舒适）、缩略图开关与默认视图；设置页重组为外观 / 浏览 / 工具 / 关于，宽屏（≥720dp）改为左侧导航 + 右侧内容；平板默认双栏；「更多」菜单瘦身，顶栏精简为搜索 / 书签与最近 / 更多，显示隐藏文件、索引重建、授权文件夹、网络位置管理与关于 / 更新说明移入设置；空状态与标签条、选择栏适配大字号。\n" +
                "0.14.0：编辑器深化与压缩包性能——查找替换支持正则（`.*` 开关、\$1 分组引用、非法写法与超时提示）与纯文本；支持自动换行开关、自动缩进、括号与引号配对、Tab 与多行缩进；压缩包新增 zip 并行解压、最近 3 份目录树缓存（上限 30 万条）、按扩展名与 64 KB 样本判断是否压缩、256 KB 缓冲与 SAF 压缩包流式缓存。流式压缩包边读边显示列表与 RAR 整条目内存风险留待后续。\n" +
                "0.13.0：网络位置——复用上游 arke-remote 接入 SFTP（russh + known_hosts 主机指纹校验）、WebDAV（HTTPS / HTTP）与 FTP；「存储位置」页列出已保存的连接，右上角菜单「网络位置…」可添加 / 编辑 / 删除；支持浏览、预览（文本 / Office / 图片 / RAW / SVG / EPUB / 音视频 / PDF / 压缩包只读浏览）、新建文件夹、重命名、永久删除（不进回收站）、复制 / 移动（本机 ↔ 远程、远程 ↔ 远程）、文本编辑保存（整份上传）与压缩为 zip 上传；首次连接确认主机指纹、FTP / 纯 HTTP 明文协议二次确认，密码可选经 Android Keystore 加密记住；连接与密码只保存在本机，应用平时不联网。远程压缩包暂不支持直接解压与修改（先下载到本机），SMB 未做。\n" +
                "0.12.0：压缩包深化——新增 RAR4 / RAR5（纯 Rust 解码，支持固实包与 RAR5 分卷）与 tar.xz / tar.bz2 / tar.zst；zip / 7z / RAR 分卷可浏览解压；加密 zip / 7z 弹密码框（输错重试，RAR 加密暂不支持）；解压支持应用内选择本机目录；zip 包内可新建文件夹、添加文件、重命名、删除（整包原子重写，失败不损坏原包）；SAF 压缩包≤64 MB 复制到缓存后可浏览预览。压缩创建仍仅 zip，7z / tar 创建、加密与分卷创建、条目更新回写与增量更新留待后续。\n" +
                "0.11.1：编辑体验（精简版）——编辑页新增撤销 / 重做（连续输入与连续退格合并成一步）与纯文本查找 / 替换（区分大小写、上一个 / 下一个、替换当前与全部替换，只读文件也能查找）；返回键先关闭查找面板；正则、自动缩进、括号配对、自动换行与性能打磨按计划留到 0.13 之后。\n" +
                "0.11.0：文本 / 代码编辑——文本、Markdown、配置与常见源码文件可在预览页点「编辑」进入编辑器；就地保存（本机原子替换、SAF 覆盖写入、只读提示）；自动识别 UTF-8 / UTF-8 BOM / UTF-16 LE·BE（含无 BOM）/ GB18030，并可在顶栏切换保存编码；左侧行号、等宽字体与随主题变化的语法高亮（复用 arke-formats::highlight）、光标行列、已修改标记与未保存返回确认；超过 4 MB 或二进制文件给出说明；文本 / 代码预览改为保留换行并按语言高亮。\n" +
                "0.10.3：存储与生命周期——「所有文件访问」权限被收回时自动退出受保护卷并清理失效的剪贴板与预览；标签页、路径、选中项、双栏与隐藏文件开关在应用被系统回收后自动恢复；全盘索引交给 WorkManager 后台维护；照片网格在横屏 / 折叠屏 / 平板上自适应列数。\n" +
                "0.10.2：SD 卡 / U 盘热插拔——插入时提示并自动出现在「存储位置」页；正在浏览该卷时被拔出会自动退回上一位置，正在预览该卷上的文件会关闭预览；已授权时按新卷列表重启全盘索引。\n" +
                "0.10.1：系统集成——其他应用可把文件/文本「分享」给 Arke（保存到 下载/Arke，走任务中心）；在系统「打开方式」里可选 Arke 打开文件（可预览的类型直接预览，其余保存或定位）；长按菜单可把当前文件夹固定成桌面快捷方式。\n" +
                "0.10.0：复制 / 移动 / 删除 / 压缩 / 解压交给应用级任务中心与前台服务——切后台、锁屏也能继续，通知栏显示进度并可取消；同名冲突在任意页面弹出或从通知进入处理；任务面板汇总进行中与最近任务；应用被关闭时未完成的任务下次启动会提示。加入 GitHub Actions 与 Kotlin 单元测试。\n" +
                "0.9.1：根据 Android 9 真机测试修复 PDF 阅读器退出后内存不回退（显式回收页面位图、缩小缓存预算）、目录项重复 stat、回收站路径写死包名等问题。\n" +
                    "外观：对齐原版 Arke 的配色、字体与圆角规范——frame / paper / overlay 三层底色、强调色选中淡底、彩色文件类型图标、线框界面图标与琥珀色文件夹图标。设置页可选浅色 / 深色 / 跟随系统与 10 种强调色。\n" +
                    "标签页与双栏：顶部标签页条可新建/切换/关闭，每个标签页有自己的位置栈；双栏模式下手机上下分栏、宽屏左右分栏，两栏各自独立浏览/搜索/多选，选区栏可「复制到另栏 / 移到另栏」。\n" +
                    "书签与最近：可收藏当前文件夹、一键回到最近访问的目录；顶栏标题或栏标题的定位按钮可输入路径直接跳转。\n" +
                    "搜索增强：结果与当前目录筛选会高亮命中关键词；记录最近搜索关键词；结果显示所在位置路径。\n" +
                    "文件操作：多选、新建文件夹、重命名、批量重命名、移入自建回收站、复制/移动/粘贴、分享、属性；可「撤销」，同名冲突可保留两者/覆盖/跳过；属性页可看 SHA-256 与文件夹统计。\n" +
                    "压缩包：逐层浏览目录、点内部文件先取到缓存直接预览、一键解压到同名文件夹；多选后「压缩」可打成 zip。\n" +
                    "其他预览：RAW 内嵌 JPEG 与拍摄信息；SVG 预览；Markdown/文本、Office、EPUB、图片(含缩略图/EXIF)、PDF、音视频。\n" +
                    "PDF 阅读：设置里可选「轻阅版」或「原生阅读」；轻阅版移植自 sslongxx/qingyue（MIT）。\n" +
                    "多标签与十六进制编辑、旧代码页、加密压缩包创建与常用密码库、7z / tar 创建与分卷创建、zip 条目更新回写、RAR 加密、压缩包内搜索与缩略图、流式压缩包边读边显示、SMB 网络位置、索引覆盖 SAF 目录还没开始。",
                style = MaterialTheme.typography.bodySmall,
                color = c.ink,
            )
            Text(
                "Arke 内核与图标素材采用 AGPL-3.0 许可（Koimsurai/Arke）。",
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
        }
    }
}
