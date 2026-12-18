package com.anonamit.statusdot

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.time.*
import kotlinx.coroutines.*

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType

val signal=Color(0xFFD71921)
val milk=Color(0xFFF7F7F5)
val round=RoundedCornerShape(28.dp)
val ink @Composable get()=MaterialTheme.colorScheme.onSurface
val faint @Composable get()=MaterialTheme.colorScheme.onSurfaceVariant
val paper @Composable get()=MaterialTheme.colorScheme.surface
val base @Composable get()=MaterialTheme.colorScheme.background

@Composable fun DotTheme(mode:String,content:@Composable ()->Unit) {
    val dark=mode=="Dark" || (mode=="System" && isSystemInDarkTheme())
    val scheme=if(dark) darkColorScheme(background=Color.Black,onBackground=milk,surface=Color(0xff151515),
        onSurface=milk,onSurfaceVariant=Color(0xffb2b2b0),primary=milk,onPrimary=Color.Black,
        secondaryContainer=milk,onSecondaryContainer=Color.Black,surfaceVariant=Color(0xff303030),
        primaryContainer=Color(0xff303030),onPrimaryContainer=milk,outline=Color(0xff737373),surfaceTint=Color.Transparent)
    else lightColorScheme(background=Color(0xffeeeeec),onBackground=Color.Black,surface=Color.White,
        onSurface=Color.Black,onSurfaceVariant=Color(0xff555553),primary=Color.Black,onPrimary=milk,
        secondaryContainer=Color.Black,onSecondaryContainer=milk,primaryContainer=milk,onPrimaryContainer=Color.Black,
        surfaceVariant=Color(0xffdededc),outline=Color(0xff909090),surfaceTint=Color.Transparent)
    MaterialTheme(colorScheme=scheme,content=content)
}

private val icons=mapOf(
    FREE to "000/000/004/00C/818/C30/460/6C0/380/100/000",
    SLEEP to "070/1E0/3C0/780/780/F80/FC2/7FE/7FC/3F8/0E0",
    GAME to "000/000/3FC/7FE/E77/C23/E6B/FF7/71C/000/000",
    "Working" to "000/0F0/198/7FE/FFF/FFF/060/FFF/FFF/7FE/000",
    "Busy" to "0F0/3FC/70E/603/C03/FFF/C03/603/70E/3FC/0F0",
    "Studying" to "000/000/060/1F8/7FE/FFF/1FA/062/3FC/1F8/000",
    "Gym" to "000/000/204/70E/DBB/FFF/DBB/70E/204/000/000",
    "Custom" to "060/060/060/060/FFF/FFF/060/060/060/060/000",
    "Star" to "060/060/0F0/FFF/7FE/3FC/3FC/79E/70E/402/000"
).mapValues { it.value.split('/').map{v->v.toInt(16)} }
val glyphs=icons.keys.toList()
@Composable fun Glyph(name:String,size:Dp,progress:Float?=null) {
    val color=ink
    val grid=icons[name]?:icons.getValue("Star")
    Canvas(Modifier.size(size)){
        val side=this.size.minDimension
        if(progress!=null) {
            val line=Stroke(width=3.dp.toPx(),cap=StrokeCap.Round)
            drawArc(color.copy(alpha=.13f),0f,360f,false,style=line)
            drawArc(color,-90f,progress.coerceIn(0f,1f)*360f,false,style=line)
        }
        val dx=side/(if(progress!=null) 19 else 12)
        grid.forEachIndexed{y,row->for(x in 0..11) if(row and (1 shl (11-x))!=0)
            drawCircle(color,dx*.39f,center+Offset((x-5.5f)*dx,(y-5f)*dx))}
    }
}
private val digits=listOf("0E11131519110E","040C040404040E","0E11010204081F","1E01010E01011E","02060A121F0202",
    "1F10101E01011E","0E10101E11110E","1F010204080808","0E11110E11110E","0E11110F01010E","00040000000400")
@Composable fun DotTime(display:String) {
    val value=display.substringBefore(' ').padStart(5,'0')
    val color=ink
    Row(Modifier.semantics(mergeDescendants=true){contentDescription=display},verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp,Alignment.CenterHorizontally)) {
        Canvas(Modifier.widthIn(max=240.dp).weight(1f,fill=false).fillMaxWidth().aspectRatio(4f)){
            val dx=size.width/28
            var left=0
            for(c in value) {
                val rows=digits[c.digitToIntOrNull()?:10].chunked(2)
                rows.forEachIndexed{y,h->for(x in 0..4) if(h.toInt(16) and (16 shr x)!=0)
                    drawCircle(color,.385f*dx,Offset((left+x+.5f)*dx,(y+.5f)*dx))}
                left+=if(c==':')4 else 6
            }
        }
        if(' ' in display) Text(display.substringAfter(' '),fontSize=22.sp,fontWeight=FontWeight.Medium,modifier=Modifier.clearAndSetSemantics{})
    }
}
@Composable fun Page(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal=20.dp,vertical=16.dp),
        verticalArrangement=Arrangement.spacedBy(16.dp),content=content)
}
@Composable fun Panel(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().background(paper,round).padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
}
@Composable fun Heading(text:String) = Text(text,fontWeight=FontWeight.Normal,style=MaterialTheme.typography.headlineMedium,
    modifier=Modifier.semantics{heading()})
@Composable fun Label(text:String) = Text(text.uppercase(),color=faint,style=MaterialTheme.typography.labelMedium,
    fontFamily=FontFamily.Monospace,letterSpacing=1.2.sp)
@Composable fun Hint(text:String) = Text(text,style=MaterialTheme.typography.bodyMedium,color=faint)
@Composable fun Primary(text:String,red:Boolean=false,enabled:Boolean=true,click:()->Unit) {
    val haptic=LocalHapticFeedback.current
    Button(onClick={haptic.performHapticFeedback(HapticFeedbackType.LongPress);click()},
        modifier=Modifier.fillMaxWidth().heightIn(min=56.dp),enabled=enabled,
        colors=ButtonDefaults.buttonColors(containerColor=if(red)signal else ink,contentColor=if(red)Color.White else base)) {
        Text(text,style=MaterialTheme.typography.titleMedium,textAlign=TextAlign.Center)
    }
}
@Composable fun Link(text:String,enabled:Boolean=true,click:()->Unit) {
    TextButton(onClick=click,enabled=enabled,modifier=Modifier.heightIn(min=48.dp)) {Text(text,textAlign=TextAlign.Center)}
}
@Composable fun Toggle(title:String,checked:Boolean,help:String?=null,enabled:Boolean=true,change:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),
        verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){
            Text(title)
            help?.let{Hint(it)}
        }
        Switch(checked,change,enabled=enabled,modifier=Modifier.semantics{contentDescription=title})
    }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable fun Wrap(content:@Composable FlowRowScope.()->Unit) {
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp),content=content)
}
@Composable fun <T> Options(items:List<T>,selected:T,label:(T)->String={it.toString()},change:(T)->Unit) {
    Wrap {items.forEach {item->
        val on=item==selected
        Surface(onClick={change(item)},shape=CircleShape,color=if(on)ink else MaterialTheme.colorScheme.surfaceVariant,
            contentColor=if(on)base else ink,modifier=Modifier.heightIn(min=48.dp).semantics{this.selected=on}){
            Box(Modifier.padding(horizontal=16.dp,vertical=12.dp),contentAlignment=Alignment.Center){
                Text(label(item),style=MaterialTheme.typography.labelLarge)
            }
        }
    }}
}
@Composable fun Field(title:String,value:String,number:Boolean=false,lines:Int=1,change:(String)->Unit) {
    OutlinedTextField(value,change,label={Text(title)},singleLine=lines==1,minLines=lines,shape=RoundedCornerShape(18.dp),
        keyboardOptions=KeyboardOptions(keyboardType=if(number)KeyboardType.Phone else KeyboardType.Text),
        modifier=Modifier.fillMaxWidth())
}
@Composable fun Count(title:String,value:Int,range:IntRange,change:(Int)->Unit) {
    var input by remember { mutableStateOf(value.toString()) }
    LaunchedEffect(value){ if(input.toIntOrNull()!=value) input=value.toString() }
    Field(title,input,true){v->
        input=v.filter{it.isDigit()}.take(5)
        input.toIntOrNull()?.takeIf{it in range}?.let(change)
    }
    if(input.toIntOrNull() !in range) Hint("Enter ${range.first}–${range.last}. Keeping $value.")
}
@Composable fun Expand(title:String,initial:Boolean=false,content:@Composable ColumnScope.()->Unit) {
    var open by remember{mutableStateOf(initial)}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min=52.dp).clickable{open=!open},verticalAlignment=Alignment.CenterVertically){
            Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            Text(if(open)"−" else "+",fontSize=24.sp)
        }
        if(open) content()
    }
}
@Composable fun Confirm(title:String,body:String,action:String,dismiss:()->Unit,accept:()->Unit) {
    AlertDialog(onDismissRequest=dismiss,title={Text(title)},text={Text(body)},
        confirmButton={Link(action){dismiss();accept()}},dismissButton={Link("Cancel",click=dismiss)})
}
