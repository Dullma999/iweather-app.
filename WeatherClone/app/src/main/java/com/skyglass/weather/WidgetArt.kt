package com.skyglass.weather

import android.content.Context
import android.graphics.*
import android.util.Base64
import kotlin.math.*

/** Everything the widgets draw: scenes, weather, icons and small charts. */
object WidgetArt {
 private val scenes=HashMap<String,Bitmap>()
 /** The app's own landscape paintings, decoded at half size. */
 @Synchronized private fun scene(c:Context,name:String):Bitmap?=scenes[name]?:runCatching{
  val bytes=Base64.decode(c.assets.open("scene_$name.b64").use{it.readBytes()},Base64.DEFAULT)
  BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply{inSampleSize=2})
 }.getOrNull()?.also{scenes[name]=it}

 fun snowy(code:Int)=code in 71..77||code==85||code==86
 fun rainy(code:Int)=code in 51..67||code in 80..82||code in 95..99

 private fun rounded(w:Int,h:Int,r:Float)=Path().apply{addRoundRect(0f,0f,w.toFloat(),h.toFloat(),r,r,Path.Direction.CW)}
 private fun rnd(i:Int,salt:Int):Float{var h=(i+1)*374761393+salt*668265263;h=(h xor (h ushr 13))*1274126177;h=h xor (h ushr 16);return (h and 0xFFFFFF)/16777216f}
 private fun paint(color:Int=-1,alpha:Int=255)=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply{this.color=color;this.alpha=alpha}

 /** Real landscape for the time of day, with the current sky painted over it. */
 fun live(c:Context,w:Int,h:Int,r:Float,part:String,code:Int,opacity:Int):Bitmap{
  val out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888); val cv=Canvas(out)
  cv.saveLayerAlpha(0f,0f,w.toFloat(),h.toFloat(),opacity*255/100)
  cv.save(); cv.clipPath(rounded(w,h,r))
  val wf=w.toFloat(); val hf=h.toFloat()
  val img=scene(c,part)
  if(img!=null){
   val s=max(wf/img.width,hf/img.height); val sw=(wf/s).toInt(); val sh=(hf/s).toInt()
   val x=(img.width-sw)/2; val y=((img.height-sh)*.42f).toInt()
   cv.drawBitmap(img,Rect(x,y,x+sw,y+sh),RectF(0f,0f,wf,hf),paint())
  }else cv.drawColor(if(part=="night")0xff0b1c33.toInt() else 0xff3f7fb5.toInt())
  val night=part=="night"; val wet=rainy(code); val snow=snowy(code); val fog=code==45||code==48
  if(part=="day"&&code<=2){
   val cx=wf*.80f; val cy=hf*.20f; val R=max(hf,wf*.4f)*.75f
   cv.drawCircle(cx,cy,R,paint().apply{shader=RadialGradient(cx,cy,R,intArrayOf(0xccfff1c0.toInt(),0x55ffdc8a,0),floatArrayOf(0f,.25f,1f),Shader.TileMode.CLAMP)})
  }
  if(code>=2){
   val heavy=code>=3
   if(heavy) cv.drawRect(0f,0f,wf,hf,paint().apply{shader=LinearGradient(0f,0f,0f,hf,if(night)0x99121c2a.toInt() else if(wet)0xb2495868.toInt() else 0x997f8fa0.toInt(),if(night)0x33121c2a else 0x337f8fa0,Shader.TileMode.CLAMP)})
   val n=if(heavy)9 else 4
   for(i in 0 until n){
    val cx=rnd(i,311)*wf; val cy=rnd(i,313)*hf*.30f; val R=max(wf*.16f,hf*.30f)*(.7f+rnd(i,317)*.6f)
    val tone=if(night)0x3d4b5d else if(wet)0x6b7a89 else if(heavy)0xb9c5d0 else 0xffffff
    for(k in -1..1){ val px=cx+k*R*.55f; cv.save(); cv.scale(1f,.42f,px,cy)
     cv.drawCircle(px,cy,R,paint().apply{shader=RadialGradient(px,cy,R,(if(heavy)0x8c000000.toInt() else 0x80000000.toInt()) or tone,tone,Shader.TileMode.CLAMP)}); cv.restore() }
   }
  }
  if(snow) cv.drawRect(0f,hf*.45f,wf,hf,paint().apply{shader=LinearGradient(0f,hf*.45f,0f,hf,0x00eef5fb,0x8ceef5fb.toInt(),Shader.TileMode.CLAMP)})
  if(fog) for(i in 0..4){ val y=hf*(.12f+i*.2f)
   cv.drawRect(0f,y-hf*.12f,wf,y+hf*.12f,paint().apply{shader=LinearGradient(0f,y-hf*.12f,0f,y+hf*.12f,intArrayOf(0,if(night)0x669aa7b4 else 0x99dfe6ec.toInt(),0),null,Shader.TileMode.CLAMP)}) }
  // Even shade so white text reads on every scene.
  cv.drawRect(0f,0f,wf,hf,paint().apply{shader=LinearGradient(0f,0f,0f,hf,intArrayOf(0x66081420,0x3d081420,0x7a081420),null,Shader.TileMode.CLAMP)})
  cv.restore()
  cv.drawPath(Path().apply{addRoundRect(.75f,.75f,wf-.75f,hf-.75f,r,r,Path.Direction.CW)},paint(-1,56).apply{style=Paint.Style.STROKE;strokeWidth=1.5f})
  cv.restore()
  return out
 }

 /** Frame [n] of 4 of falling rain or snow. The pattern repeats, so the loop is seamless. */
 fun falling(w:Int,h:Int,r:Float,px:Float,snow:Boolean,n:Int):Bitmap{
  val out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888); val cv=Canvas(out); cv.clipPath(rounded(w,h,r))
  val period=(if(snow)56f else 120f)*px; val shift=period*n/4f
  val per=max(6,(w*period/(px*px)/(if(snow)560f else 700f)).toInt())
  val p=paint()
  var top=-period+shift
  while(top<h){
   for(i in 0 until per){
    val x=rnd(i,11)*w; val y=top+rnd(i,23)*period
    if(snow){ p.alpha=(95+rnd(i,41)*130).toInt(); cv.drawCircle(x+sin((n/4f+rnd(i,7))*2*PI).toFloat()*2f*px,y,(.8f+rnd(i,37)*1.5f)*px,p) }
    else{ val len=(8f+rnd(i,27)*9f)*px; p.alpha=(60+rnd(i,33)*80).toInt(); p.strokeWidth=.9f*px; cv.drawLine(x,y,x-len*.16f,y+len,p) }
   }
   top+=period
  }
  return out
 }

 private val icons=HashMap<String,Bitmap>()
 fun icon(code:Int,day:Boolean):Bitmap{
  val kind=when{code<=1->"clear";code==2->"partly";code==3->"cloud";code==45||code==48->"fog";code in 95..99->"storm"
   snowy(code)->"snow";code in 56..57||code in 66..67->"ice";code in 51..55->"drizzle";else->"rain"}
  val key=kind+if(day)"" else "n"
  return synchronized(icons){icons.getOrPut(key){drawIcon(kind,day)}}
 }
 private fun sun(cv:Canvas,x:Float,y:Float,r:Float){
  cv.drawCircle(x,y,r*1.75f,paint().apply{shader=RadialGradient(x,y,r*1.75f,intArrayOf(0x99ffc94d.toInt(),0x33ffc94d,0),floatArrayOf(.45f,.7f,1f),Shader.TileMode.CLAMP)})
  cv.drawCircle(x,y,r,paint().apply{shader=RadialGradient(x-r*.3f,y-r*.35f,r*1.5f,0xfffff2b0.toInt(),0xffffa51f.toInt(),Shader.TileMode.CLAMP)})
 }
 private fun crescent(cv:Canvas,x:Float,y:Float,r:Float){
  val moon=Path().apply{addCircle(x,y,r,Path.Direction.CW);op(Path().apply{addCircle(x+r*.48f,y-r*.26f,r*.86f,Path.Direction.CW)},Path.Op.DIFFERENCE)}
  cv.drawCircle(x,y,r*1.5f,paint().apply{shader=RadialGradient(x,y,r*1.5f,0x55d8e6ff,0x00d8e6ff,Shader.TileMode.CLAMP)})
  cv.drawPath(moon,paint().apply{shader=LinearGradient(x-r,y-r,x+r,y+r,0xfffdf6d8.toInt(),0xffd9cfa0.toInt(),Shader.TileMode.CLAMP)})
 }
 private fun cloud(cv:Canvas,x:Float,y:Float,s:Float,light:Int,dark:Int){
  val p=Path().apply{addCircle(x-22*s,y+4*s,15*s,Path.Direction.CW)
   for((dx,dy,r) in listOf(Triple(-4f,-8f,20f),Triple(18f,1f,16f)))op(Path().apply{addCircle(x+dx*s,y+dy*s,r*s,Path.Direction.CW)},Path.Op.UNION)
   op(Path().apply{addRoundRect(x-37*s,y-2*s,x+34*s,y+19*s,10.5f*s,10.5f*s,Path.Direction.CW)},Path.Op.UNION)}
  cv.save();cv.translate(0f,2.5f*s);cv.drawPath(p,paint(0xff000000.toInt(),40).apply{maskFilter=BlurMaskFilter(4*s,BlurMaskFilter.Blur.NORMAL)});cv.restore()
  cv.drawPath(p,paint().apply{shader=LinearGradient(x,y-28*s,x,y+19*s,light,dark,Shader.TileMode.CLAMP)})
 }
 private fun drawIcon(kind:String,day:Boolean):Bitmap{
  val out=Bitmap.createBitmap(144,144,Bitmap.Config.ARGB_8888); val cv=Canvas(out); cv.scale(1.44f,1.44f)
  val white=0xffffffff.toInt(); val pale=0xffc9d6e2.toInt(); val grey=0xffd3dce5.toInt(); val storm=0xff8494a6.toInt()
  fun drop(x:Float,y:Float,s:Float=1f)=cv.drawPath(Path().apply{moveTo(x+2*s,y);cubicTo(x-1*s,y+7*s,x-5*s,y+9*s,x-4*s,y+13*s);cubicTo(x-3*s,y+17*s,x+3*s,y+16*s,x+3.5f*s,y+12*s);cubicTo(x+4*s,y+8*s,x+3*s,y+4*s,x+2*s,y);close()},
   paint().apply{shader=LinearGradient(x,y,x,y+16*s,0xffa6dcff.toInt(),0xff2f8fe8.toInt(),Shader.TileMode.CLAMP)})
  fun flake(x:Float,y:Float,r:Float){val p=paint().apply{strokeWidth=2.2f;strokeCap=Paint.Cap.ROUND};for(k in 0..2){val a=k*PI/3;val dx=(cos(a)*r).toFloat();val dy=(sin(a)*r).toFloat();cv.drawLine(x-dx,y-dy,x+dx,y+dy,p)}}
  when(kind){
   "clear"->if(day)sun(cv,50f,50f,26f) else crescent(cv,50f,50f,28f)
   "partly"->{if(day)sun(cv,64f,36f,20f) else crescent(cv,64f,34f,20f);cloud(cv,46f,60f,1f,white,pale)}
   "cloud"->{cloud(cv,62f,42f,.72f,grey,0xff9fb0c0.toInt());cloud(cv,46f,58f,1.05f,white,pale)}
   "fog"->{cloud(cv,50f,38f,.95f,white,pale);for(i in 0..2)cv.drawLine(20f+i*5,66f+i*10,80f-(i%2)*8,66f+i*10,paint(0xffdde6ee.toInt()).apply{strokeWidth=5f;strokeCap=Paint.Cap.ROUND})}
   "storm"->{cloud(cv,50f,40f,1.1f,grey,storm);cv.drawPath(Path().apply{moveTo(54f,56f);lineTo(40f,77f);lineTo(50f,77f);lineTo(44f,95f);lineTo(64f,70f);lineTo(53f,70f);lineTo(60f,56f);close()},paint().apply{shader=LinearGradient(50f,56f,50f,95f,0xfffff09a.toInt(),0xffffa60f.toInt(),Shader.TileMode.CLAMP)});drop(28f,66f,.8f);drop(74f,66f,.8f)}
   "snow"->{cloud(cv,50f,38f,1.08f,white,pale);flake(30f,74f,7f);flake(52f,82f,7f);flake(72f,72f,7f)}
   "ice"->{cloud(cv,50f,38f,1.08f,grey,storm);drop(32f,64f);flake(52f,80f,7f);drop(72f,64f)}
   "drizzle"->{cloud(cv,50f,40f,1.08f,white,pale);drop(36f,66f,.8f);drop(62f,70f,.8f)}
   else->{cloud(cv,50f,38f,1.08f,grey,storm);drop(30f,64f);drop(50f,71f);drop(70f,64f)}
  }
  return out
 }

 fun rangeBar(lo:Double,hi:Double,min:Double,max:Double):Bitmap{
  val out=Bitmap.createBitmap(160,10,Bitmap.Config.ARGB_8888); val cv=Canvas(out); val span=(max-min).coerceAtLeast(1.0)
  cv.drawRoundRect(0f,0f,160f,10f,5f,5f,paint(0xff000000.toInt(),70))
  val a=((lo-min)/span*160).toFloat(); val b=((hi-min)/span*160).toFloat().coerceAtLeast(a+10f)
  cv.drawRoundRect(a,0f,b,10f,5f,5f,paint().apply{shader=LinearGradient(0f,0f,160f,0f,intArrayOf(0xff4aa3ff.toInt(),0xff7fe0d0.toInt(),0xffffd76a.toInt(),0xffff9a4d.toInt()),null,Shader.TileMode.CLAMP)})
  return out
 }
 private val aqiColors=listOf(0xff55c97a,0xfff2d046,0xfff59a3c,0xffe8504f,0xff9b59c6,0xff8c2f45).map{it.toInt()}
 fun aqiDial(aqi:Int?,ink:Int):Bitmap{
  val out=Bitmap.createBitmap(240,200,Bitmap.Config.ARGB_8888); val cv=Canvas(out); val box=RectF(22f,22f,218f,218f)
  val p=paint().apply{style=Paint.Style.STROKE;strokeWidth=20f}
  for(i in 0..5){p.color=aqiColors[i];p.strokeCap=if(i==0||i==5)Paint.Cap.ROUND else Paint.Cap.BUTT;cv.drawArc(box,160f+i*36.7f,36.7f,false,p)}
  if(aqi!=null){
   // Each colour is one official band: 50, 100, 150, 200, 300, 500.
   val edges=listOf(0,50,100,150,200,300,500); val v=aqi.coerceIn(0,500); val b=(0..5).first{v<=edges[it+1]}
   val a=Math.toRadians(160.0+36.7*(b+(v-edges[b]).toDouble()/(edges[b+1]-edges[b])))
   cv.drawCircle((120+98*cos(a)).toFloat(),(120+98*sin(a)).toFloat(),15f,paint()); cv.drawCircle((120+98*cos(a)).toFloat(),(120+98*sin(a)).toFloat(),9f,paint(aqiColors[b]))
  }
  val t=paint(ink).apply{textAlign=Paint.Align.CENTER;typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)}
  t.textSize=62f; cv.drawText(aqi?.toString()?:"—",120f,136f,t); t.textSize=24f; cv.drawText("AQI",120f,170f,t)
  return out
 }
 /** The sun's path today; [at] is 0 at sunrise and 1 at sunset, outside that at night. */
 fun sunArc(at:Float,ink:Int):Bitmap{
  val out=Bitmap.createBitmap(320,170,Bitmap.Config.ARGB_8888); val cv=Canvas(out); val box=RectF(40f,26f,280f,266f)
  val p=paint(ink,110).apply{style=Paint.Style.STROKE;strokeWidth=5f;pathEffect=DashPathEffect(floatArrayOf(10f,9f),0f)}
  cv.drawArc(box,180f,180f,false,p)
  if(at in 0f..1f){
   cv.drawArc(box,180f,180f*at,false,paint(0xffffc64d.toInt()).apply{style=Paint.Style.STROKE;strokeWidth=7f;strokeCap=Paint.Cap.ROUND})
   val a=PI+PI*at; sun(cv,(160+120*cos(a)).toFloat(),(146+120*sin(a)).toFloat(),15f)
  }
  cv.drawLine(14f,146f,306f,146f,paint(ink,150).apply{strokeWidth=3f})
  return out
 }
 const val LUNAR=29.530588853
 fun moonAge(now:Long)=((now/86400000.0-10962.7597)%LUNAR+LUNAR)%LUNAR // new moon 2000-01-06 18:14 UTC
 fun moonName(age:Double)=listOf("New moon","Waxing crescent","First quarter","Waxing gibbous","Full moon","Waning gibbous","Last quarter","Waning crescent")[((age/LUNAR*8+.5).toInt())%8]
 fun moonLit(age:Double)=((1-cos(2*PI*age/LUNAR))/2*100).roundToInt()
 fun moon(age:Double):Bitmap{
  val out=Bitmap.createBitmap(150,150,Bitmap.Config.ARGB_8888); val cv=Canvas(out); val r=62f
  cv.drawCircle(75f,75f,r+12,paint().apply{shader=RadialGradient(75f,75f,r+12,intArrayOf(0x55dfe8ff,0),floatArrayOf(.8f,1f),Shader.TileMode.CLAMP)})
  cv.drawCircle(75f,75f,r,paint(0xff27313f.toInt()))
  val k=cos(2*PI*age/LUNAR).toFloat(); val waxing=age<LUNAR/2; val lit=Path()
  lit.moveTo(75f,75f-r)
  for(i in 0..60){val a=PI*i/60;lit.lineTo(75f+(if(waxing)1 else -1)*r*sin(a).toFloat(),75f-r*cos(a).toFloat())}
  for(i in 60 downTo 0){val a=PI*i/60;lit.lineTo(75f+(if(waxing)1 else -1)*k*r*sin(a).toFloat(),75f-r*cos(a).toFloat())}
  lit.close(); cv.save(); cv.clipPath(lit)
  cv.drawCircle(75f,75f,r,paint().apply{shader=RadialGradient(60f,55f,r*1.7f,0xfffffbea.toInt(),0xffb9b39d.toInt(),Shader.TileMode.CLAMP)})
  for((x,y,s) in listOf(Triple(56f,58f,13f),Triple(88f,50f,9f),Triple(80f,86f,15f),Triple(54f,94f,8f),Triple(104f,78f,7f)))cv.drawCircle(x,y,s,paint(0xff8f8a78.toInt(),70))
  cv.restore(); return out
 }
}
