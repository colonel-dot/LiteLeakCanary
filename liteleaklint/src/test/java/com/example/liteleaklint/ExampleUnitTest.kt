package com.example.liteleaklint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import org.junit.Test

/**
 * LiteLeakLint 检测器单元测试。
 */
class HandlerLeakDetectorTest : LintDetectorTest() {
    override fun getDetector() = HandlerLeakDetector()
    override fun getIssues() = listOf(HandlerLeakDetector.ISSUE)

    @Test
    fun testNonStaticHandlerInActivity_shouldWarn() {
        lint().files(
            java("""
                package foo;
                import android.app.Activity;
                import android.os.Bundle;
                import android.os.Handler;
                import android.os.Message;
                public class MyActivity extends Activity {
                    @Override
                    protected void onCreate(Bundle s) {
                        super.onCreate(s);
                    }
                    class MyHandler extends Handler {
                        @Override
                        public void handleMessage(Message msg) { }
                    }
                }
            """.trimIndent())
        ).run().expectWarningCount(1)
    }

    @Test
    fun testStaticHandler_shouldBeClean() {
        lint().files(
            java("""
                package foo;
                import android.app.Activity;
                import android.os.Bundle;
                import android.os.Handler;
                import android.os.Message;
                public class MyActivity extends Activity {
                    @Override
                    protected void onCreate(Bundle s) {
                        super.onCreate(s);
                    }
                    static class SafeHandler extends Handler {
                        @Override
                        public void handleMessage(Message msg) { }
                    }
                }
            """.trimIndent())
        ).run().expectClean()
    }

    @Test
    fun testHandlerOutsideAndroidComponent_shouldBeClean() {
        lint().files(
            java("""
                package foo;
                import android.os.Handler;
                import android.os.Message;
                public class MyViewModel {
                    class MyHandler extends Handler {
                        @Override
                        public void handleMessage(Message msg) { }
                    }
                }
            """.trimIndent())
        ).run().expectClean()
    }

    @Test
    fun testDirectHandlerInstantiationInActivity_shouldWarn() {
        lint().files(
            java("""
                package foo;
                import android.app.Activity;
                import android.os.Bundle;
                import android.os.Handler;
                import android.os.Looper;
                public class MyActivity extends Activity {
                    @Override
                    protected void onCreate(Bundle s) {
                        super.onCreate(s);
                        Handler handler = new Handler(Looper.getMainLooper());
                        handler.sendEmptyMessageDelayed(0, 60000);
                    }
                }
            """.trimIndent())
        ).run().expectWarningCount(1)
    }
}

class StaticFieldLeakDetectorTest : LintDetectorTest() {
    override fun getDetector() = StaticFieldLeakDetector()
    override fun getIssues() = listOf(StaticFieldLeakDetector.ISSUE)

    @Test
    fun testStaticActivityField_shouldWarn() {
        // Demo MODE_STATIC: companion object 持有 Activity
        lint().files(
            java("""
                package foo;
                import android.app.Activity;
                public class LeakyActivity extends Activity {
                    public static LeakyActivity leakedActivity;
                }
            """.trimIndent())
        ).run().expectWarningCount(1)
    }

    @Test
    fun testStaticCollectionOfActivities_shouldWarn() {
        // Demo MODE_COLLECTION: static List<Activity>
        lint().files(
            java("""
                package foo;
                import android.app.Activity;
                import java.util.List;
                import java.util.ArrayList;
                public class LeakyActivity extends Activity {
                    public static List<LeakyActivity> leakedActivities = new ArrayList<>();
                }
            """.trimIndent())
        ).run().expectWarningCount(1)
    }

    @Test
    fun testNonStaticField_shouldBeClean() {
        lint().files(
            java("""
                package foo;
                import android.app.Activity;
                import android.os.Bundle;
                public class MyActivity extends Activity {
                    private String nonStaticData = "safe";
                    @Override
                    protected void onCreate(Bundle s) { super.onCreate(s); }
                }
            """.trimIndent())
        ).run().expectClean()
    }
}

class InnerClassLeakDetectorTest : LintDetectorTest() {
    override fun getDetector() = InnerClassLeakDetector()
    override fun getIssues() = listOf(
        InnerClassLeakDetector.ISSUE_ANONYMOUS_LEAK,
        InnerClassLeakDetector.ISSUE_NON_STATIC_INNER
    )

    // ── 危险模式 → 应报 ISSUE_ANONYMOUS_LEAK ──

    @Test
    fun testAnonymousPassedToThread_shouldWarn() {
        // new Thread(匿名 Runnable) → Thread 生命周期独立于 Activity
        lint().files(
            java("""
                package foo;
                import android.app.Activity;
                public class MyActivity extends Activity {
                    public void startWork() {
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                String name = MyActivity.this.toString();
                            }
                        }).start();
                    }
                }
            """.trimIndent())
        ).run().expectWarningCount(1)
    }

    @Test
    fun testAnonymousReturnedFromMethod_shouldWarn() {
        // return 匿名类 → 调用方可持有引用
        lint().files(
            java("""
                package foo;
                import android.app.Activity;
                public class MyActivity extends Activity {
                    public Runnable createLeak() {
                        return new Runnable() {
                            @Override
                            public void run() {
                                String name = MyActivity.this.toString();
                            }
                        };
                    }
                }
            """.trimIndent())
        ).run().expectWarningCount(1)
    }

    @Test
    fun testAnonymousStoredInField_shouldWarn() {
        // 匿名类赋值给字段 → 字段生命周期可能比 Activity 长
        lint().files(
            java("""
                package foo;
                import android.app.Activity;
                public class MyActivity extends Activity {
                    private Runnable leakedRunnable;
                    public void init() {
                        leakedRunnable = new Runnable() {
                            @Override
                            public void run() {
                                String name = MyActivity.this.toString();
                            }
                        };
                    }
                }
            """.trimIndent())
        ).run().expectWarningCount(1)
    }

    // ── 安全模式 → 不应报 ──

    @Test
    fun testAnonymousLocalVariable_shouldBeClean() {
        // 局部变量 → 作用域受限，安全
        lint().files(
            java("""
                package foo;
                import android.app.Activity;
                public class MyActivity extends Activity {
                    public void helper() {
                        Runnable runnable = new Runnable() {
                            @Override
                            public void run() {
                                String name = MyActivity.this.getClass().getSimpleName();
                            }
                        };
                        runnable.run();
                    }
                }
            """.trimIndent())
        ).run().expectClean()
    }

    @Test
    fun testAnonymousSetOnClickListener_shouldBeClean() {
        // View listener → View 与 Activity 同生命周期
        lint().files(
            java("""
                package foo;
                import android.app.Activity;
                import android.view.View;
                import android.widget.Button;
                public class MyActivity extends Activity {
                    public void setupViews() {
                        Button btn = new Button(this);
                        btn.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                String name = MyActivity.this.toString();
                            }
                        });
                    }
                }
            """.trimIndent())
        ).run().expectClean()
    }

    @Test
    fun testAnonymousPassedToHandlerPost_shouldBeClean() {
        // Handler.post → HandlerLeakDetector 已覆盖，InnerClassLeakDetector 不重复报
        lint().files(
            java("""
                package foo;
                import android.app.Activity;
                import android.os.Handler;
                import android.os.Looper;
                public class MyActivity extends Activity {
                    public void doPost() {
                        new Handler(Looper.getMainLooper()).post(new Runnable() {
                            @Override
                            public void run() {
                                String name = MyActivity.this.toString();
                            }
                        });
                    }
                }
            """.trimIndent())
        ).run().expectClean()
    }

    // ── 非静态内部类（行为不变） ──

    @Test
    fun testNonStaticInnerClass_shouldWarn() {
        lint().files(
            java("""
                package foo;
                import android.app.Activity;
                import android.os.Bundle;
                public class MyActivity extends Activity {
                    @Override
                    protected void onCreate(Bundle s) { super.onCreate(s); }
                    class MyListener implements Runnable {
                        @Override public void run() { }
                    }
                }
            """.trimIndent())
        ).run().expectWarningCount(1)
    }

    @Test
    fun testStaticInnerClass_shouldBeClean() {
        lint().files(
            java("""
                package foo;
                import android.app.Activity;
                import android.os.Bundle;
                public class MyActivity extends Activity {
                    @Override
                    protected void onCreate(Bundle s) { super.onCreate(s); }
                    static class SafeListener implements Runnable {
                        @Override public void run() { }
                    }
                }
            """.trimIndent())
        ).run().expectClean()
    }
}
