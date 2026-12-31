package ing.ovenl.toast.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ing.ovenl.toast.R

/** Shared native companion hierarchy. Text reflows and the body, never the pinned actions, scrolls. */
@Composable
fun CompanionHeader(title:String,onBack:()->Unit,backLabel:String=stringResource(R.string.back_editor_accessibility),
                    compact:Boolean=false,backModifier:Modifier=Modifier,hasAction:Boolean=false,action:@Composable RowScope.()->Unit={}) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start=8.dp,end=14.dp,top=4.dp,bottom=12.dp)) {
        val reflow=hasAction && maxWidth<420.dp && LocalDensity.current.fontScale>1.3f
        Column {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=onBack,modifier=backModifier.size(48.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_back),backLabel,Modifier.size(28.dp),tint=ToastChrome.Text)
                }
                if(reflow) Spacer(Modifier.weight(1f))
                else Text(title,fontSize=26.sp,lineHeight=32.sp,fontWeight=FontWeight.Bold,color=ToastChrome.Text,
                    modifier=Modifier.weight(1f).padding(start=4.dp).semantics {heading()})
                action()
            }
            // At large text the title needs the full width, including the back button's column.
            if(reflow) Text(title,fontSize=26.sp,lineHeight=32.sp,fontWeight=FontWeight.Bold,color=ToastChrome.Text,
                modifier=Modifier.fillMaxWidth().padding(start=8.dp).semantics {heading()})
        }
    }
}

@Composable
fun CompanionEmpty(title:String,help:String,@DrawableRes icon:Int,modifier:Modifier=Modifier) {
    Column(modifier.padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Icon(painterResource(icon),null,Modifier.size(56.dp),tint=ToastChrome.Secondary)
        Text(title,fontSize=22.sp,lineHeight=28.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center,modifier=Modifier.semantics { heading() })
        Text(help,fontSize=15.sp,lineHeight=22.sp,color=ToastChrome.Secondary,textAlign=TextAlign.Center)
    }
}

@Composable
fun compactThemeName(name:String,compact:Boolean=true):String = if(compact && name=="Classic White on Black") stringResource(R.string.classic_short) else name
