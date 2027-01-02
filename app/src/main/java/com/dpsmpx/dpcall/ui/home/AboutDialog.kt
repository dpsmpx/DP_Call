// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui.home

import com.dpsmpx.dpcall.ui.components.DpDialog
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dpsmpx.dpcall.BuildConfig
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.update.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive

private const val REPOSITORY="https://github.com/dpsmpx/DP_Call"
private data class Notice(val title:Int,val path:String)
private const val MAX_NOTICE_CHARS=16*1024*1024

@Composable internal fun AboutDialog(onDismiss:()->Unit){
    val context=LocalContext.current
    var notice by remember{mutableStateOf<Notice?>(null)}
    var linkFailed by remember{mutableStateOf(false)}
    fun open(url:String){
        linkFailed=runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}.isFailure
    }
    val notices=remember{
        buildList{
            add(Notice(R.string.about_maven,"about/maven.txt"))
            add(Notice(R.string.about_coverage,"about/coverage.tsv"))
            add(Notice(R.string.about_binary,"about/binary-notices.txt"))
            add(Notice(R.string.about_carrier,"carrier-licenses.txt"))
            add(Notice(R.string.about_webrtc,"about/getstream.txt"))
            add(Notice(R.string.about_tor,"about/tor-wrapper.txt"))
            add(Notice(R.string.about_rnnoise,"rnnoise-LICENSE.txt"))
            add(Notice(R.string.about_llama,"llama-LICENSE.txt"))
            add(Notice(R.string.about_project_license,"about/project-GPL-3.0.txt"))
            add(Notice(R.string.about_historical,"about/historical-MIT.txt"))
        }
    }
    DpDialog(
        bodyScrolls = true, onDismissRequest=onDismiss,title={Text(stringResource(R.string.about_title))},
        text={LazyColumn(verticalArrangement=Arrangement.spacedBy(4.dp)){
            item{
                Text("DP Call",style=MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.about_version,UpdateChecker.installedVersion(context)))
                Text(stringResource(R.string.about_developer,"dpsmpx"))
                Text(stringResource(R.string.about_description))
                Text(stringResource(if(BuildConfig.SYSTEM_DIALER)R.string.about_dialer_enabled else R.string.about_dialer_disabled),
                    style=MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.about_models),style=MaterialTheme.typography.bodySmall)
                Text(REPOSITORY,style=MaterialTheme.typography.bodySmall)
                TextButton(onClick={open(REPOSITORY)}){Text(stringResource(R.string.about_repository))}
                TextButton(onClick={open(REPOSITORY+"/blob/feature/optimization-o3/LICENSE")}){Text(stringResource(R.string.about_license_source))}
                if(linkFailed)Text(stringResource(R.string.about_link_failed),color=MaterialTheme.colorScheme.error)
                HorizontalDivider()
                Text(stringResource(R.string.about_components),style=MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.about_scope),style=MaterialTheme.typography.bodySmall)
            }
            items(notices,key={it.path}){entry->
                OutlinedButton(onClick={notice=entry},modifier=Modifier.fillMaxWidth()){
                    Text(stringResource(entry.title))
                }
            }
        }},confirmButton={TextButton(onClick=onDismiss){Text(stringResource(R.string.close))}})
    notice?.let{entry->NoticeDialog(entry,onDismiss={notice=null})}
}

@Composable private fun NoticeDialog(notice:Notice,onDismiss:()->Unit){
    val context=LocalContext.current
    var lines by remember(notice.path){mutableStateOf<List<String>?>(null)}
    var failed by remember(notice.path){mutableStateOf(false)}
    LaunchedEffect(notice.path){
        try{
            lines=withContext(Dispatchers.IO){
                context.assets.open(notice.path).bufferedReader(Charsets.UTF_8).use{reader->
                    val blocks=ArrayList<String>()
                    val scratch=CharArray(4096)
                    var total=0
                    while(true){
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        val n=reader.read(scratch)
                        if(n<0)break
                        total+=n;require(total<=MAX_NOTICE_CHARS)
                        blocks.add(String(scratch,0,n))
                    }
                    require(blocks.isNotEmpty());blocks
                }
            }
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){failed=true}
    }
    DpDialog(
        bodyScrolls = true, onDismissRequest=onDismiss,title={Text(stringResource(notice.title))},
        text={
            if(failed)Text(stringResource(R.string.about_notice_failed))
            else if(lines==null)LinearProgressIndicator(Modifier.fillMaxWidth())
            else LazyColumn(Modifier.heightIn(max=480.dp)){
                items(lines.orEmpty()){block->Text(block,style=MaterialTheme.typography.bodySmall)}
            }
        },confirmButton={TextButton(onClick=onDismiss){Text(stringResource(R.string.close))}})
}
